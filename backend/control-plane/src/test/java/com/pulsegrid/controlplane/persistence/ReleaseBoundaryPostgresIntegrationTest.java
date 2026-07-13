package com.pulsegrid.controlplane.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.controlplane.auth.AuthUserRepository;
import com.pulsegrid.controlplane.auth.OAuthAccountService;
import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import com.pulsegrid.controlplane.jobs.JobListQuery;
import com.pulsegrid.controlplane.jobs.JobPage;
import com.pulsegrid.controlplane.jobs.JobSubmissionService;
import com.pulsegrid.controlplane.projection.PublicPayloadSanitizer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({AuthUserRepository.class, OAuthAccountService.class})
@Testcontainers
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ReleaseBoundaryPostgresIntegrationTest {
    private static final UUID EUROPE_CLUSTER = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID AMERICAS_CLUSTER = UUID.fromString("10000000-0000-0000-0000-000000000002");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withStartupTimeout(Duration.ofMinutes(2));

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired OAuthAccountService oauthAccounts;
    @Autowired JdbcTemplate jdbc;

    @Test
    void concurrentFirstOAuthLoginCreatesOneUserAndOneProviderLink() throws Exception {
        String email = "release-oauth-" + UUID.randomUUID() + "@example.test";
        int callers = 6;
        CountDownLatch ready = new CountDownLatch(callers);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(callers)) {
            var futures = java.util.stream.IntStream.range(0, callers)
                    .mapToObj(index -> executor.submit(() -> {
                        ready.countDown();
                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Concurrent OAuth test did not start in time.");
                        }
                        return oauthAccounts.resolve(
                                "github", "subject-" + email, email, "Release User", null);
                    }))
                    .toList();

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<UUID> userIds = futures.stream().map(future -> {
                try {
                    return future.get(20, TimeUnit.SECONDS).userId();
                } catch (Exception exception) {
                    throw new AssertionError("Concurrent OAuth resolution failed.", exception);
                }
            }).toList();

            assertThat(userIds).containsOnly(userIds.getFirst());
        }

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM users WHERE lower(email)=lower(?)", Integer.class, email)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM oauth_accounts WHERE provider='github' AND provider_subject=?",
                Integer.class, "subject-" + email)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM user_settings s
                JOIN users u ON u.id=s.user_id WHERE lower(u.email)=lower(?)
                """, Integer.class, email)).isEqualTo(1);
    }

    @Test
    void clusterJobsUseActualPlacementAndRemainOwnerScoped() {
        UUID owner = createUser("release-owner");
        UUID anotherOwner = createUser("release-other");
        UUID preferredEuropePlacedAmericas = createJob(owner, "preferred-europe", "eu", AMERICAS_CLUSTER,
                "RUNNING", null);
        UUID placedEurope = createJob(owner, "placed-europe", "am", EUROPE_CLUSTER,
                "FAILED", "Authorization: Bearer secret-value at C:\\private\\worker.log");
        createJob(anotherOwner, "other-owner-job", "eu", EUROPE_CLUSTER, "RUNNING", null);

        JobSubmissionService service = jobQueryService();
        JobListQuery firstPage = new JobListQuery(
                null, List.of(), null, null, null, null, 0, 10, "createdAt,desc");

        JobPage europe = service.listForCluster(owner, EUROPE_CLUSTER, firstPage);
        JobPage americas = service.listForCluster(owner, AMERICAS_CLUSTER, firstPage);

        assertThat(europe.items()).singleElement().satisfies(job -> {
            assertThat(job.id()).isEqualTo(placedEurope);
            assertThat(job.lastError()).isEqualTo("Execution did not complete successfully.");
            assertThat(job.lastError()).doesNotContain("secret-value", "C:\\private");
        });
        assertThat(americas.items()).extracting(job -> job.id())
                .containsExactly(preferredEuropePlacedAmericas);
    }

    private JobSubmissionService jobQueryService() {
        return new JobSubmissionService(
                new NamedParameterJdbcTemplate(jdbc),
                new JsonbMapper(new ObjectMapper().findAndRegisterModules()),
                null,
                null,
                Clock.systemUTC(),
                new PublicPayloadSanitizer());
    }

    private UUID createUser(String prefix) {
        UUID id = UUID.randomUUID();
        String email = prefix + "-" + id + "@example.test";
        jdbc.update("""
                INSERT INTO users(id, username, email, password_hash, display_name)
                VALUES (?, ?, ?, null, ?)
                """, id, email, email, prefix);
        jdbc.update("INSERT INTO user_settings(user_id) VALUES (?)", id);
        return id;
    }

    private UUID createJob(UUID userId, String name, String preferredRegion, UUID actualCluster,
            String status, String lastError) {
        UUID submissionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO job_submissions(
                    id, user_id, name, image, command, environment, preferred_region, region_mode,
                    requested_cpu, requested_memory_mb, priority, timeout_seconds, max_retries, tags)
                VALUES (?, ?, ?, 'alpine:3.20', 'echo release', '{}'::jsonb, ?, 'PREFER',
                    1, 128, 0, 60, 0, '{}'::jsonb)
                """, submissionId, userId, name, preferredRegion);
        jdbc.update("""
                INSERT INTO jobs(id, submission_id, status, last_error) VALUES (?, ?, ?, ?)
                """, jobId, submissionId, status, lastError);
        jdbc.update("""
                INSERT INTO job_attempts(id, job_id, attempt_number, status, cluster_id)
                VALUES (?, ?, 1, ?, ?)
                """, attemptId, jobId, status, actualCluster);
        jdbc.update("UPDATE jobs SET current_attempt_id=? WHERE id=?", attemptId, jobId);
        return jobId;
    }
}
