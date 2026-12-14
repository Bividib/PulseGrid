package com.pulsegrid.controlplane.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.controlplane.auth.AuthUserRepository;
import com.pulsegrid.controlplane.auth.OAuthAccountService;
import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import com.pulsegrid.controlplane.jobs.JobListQuery;
import com.pulsegrid.controlplane.jobs.JobPage;
import com.pulsegrid.controlplane.jobs.JobSubmissionService;
import com.pulsegrid.controlplane.projection.PublicPayloadSanitizer;
import com.pulsegrid.controlplane.operational.OperationalQueryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.RepeatedTest;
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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({AuthUserRepository.class, OAuthAccountService.class})
@Testcontainers
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ReleaseBoundaryPostgresIntegrationTest {
    private static final UUID EUROPE_CLUSTER = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID AMERICAS_CLUSTER = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID EUROPE_WORKER = UUID.fromString("20000000-0000-0000-0000-000000000001");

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

    @RepeatedTest(5)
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
                null, List.of(), null, null, null, null, null, null, 0, 10, "createdAt,desc");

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

    @Test
    void jobListFiltersAcrossAttemptHistoryByWorkerName() {
        UUID owner = createUser("worker-filter-owner");
        UUID europeJob = createJob(owner, "europe-worker-job", "eu", EUROPE_CLUSTER,
                "SUCCEEDED", null);
        UUID americasJob = createJob(owner, "americas-worker-job", "am", AMERICAS_CLUSTER,
                "SUCCEEDED", null);
        jdbc.update("UPDATE job_attempts SET worker_id=? WHERE job_id=?",
                UUID.fromString("20000000-0000-0000-0000-000000000001"), europeJob);
        jdbc.update("UPDATE job_attempts SET worker_id=? WHERE job_id=?",
                UUID.fromString("20000000-0000-0000-0000-000000000004"), americasJob);

        JobSubmissionService service = jobQueryService();
        JobPage europe = service.list(owner, new JobListQuery(
                null, List.of(), null, null, "worker-eu", null,
                null, null, 0, 10, "createdAt,desc"));
        JobPage missing = service.list(owner, new JobListQuery(
                null, List.of(), null, null, "KAJHSCF", null,
                null, null, 0, 10, "createdAt,desc"));

        assertThat(europe.items()).extracting(job -> job.id()).containsExactly(europeJob);
        assertThat(missing.items()).isEmpty();
    }

    @Test
    void tagSuggestionsAreDistinctSearchableAndOwnerScoped() {
        UUID owner = createUser("tag-owner");
        UUID anotherOwner = createUser("tag-other");
        createJob(owner, "tagged-one", "eu", EUROPE_CLUSTER, "RUNNING", null);
        createJob(owner, "tagged-two", "eu", EUROPE_CLUSTER, "RUNNING", null);
        createJob(anotherOwner, "private-tagged", "eu", EUROPE_CLUSTER, "RUNNING", null);
        setTags(owner, "tagged-one", "{\"project\":\"pulse\",\"tier\":\"research\"}");
        setTags(owner, "tagged-two", "{\"project\":\"pulse\",\"purpose\":\"simulation\"}");
        setTags(anotherOwner, "private-tagged", "{\"secret-team\":\"other-owner\"}");

        var all = jobQueryService().tagSuggestions(owner, "", 10);
        var filtered = jobQueryService().tagSuggestions(owner, "sim", 10);

        assertThat(all.keys()).containsExactly("project", "purpose", "tier");
        assertThat(all.values().get("project")).containsExactly("pulse");
        assertThat(all.keys()).doesNotContain("secret-team");
        assertThat(all.values().values()).allSatisfy(values -> assertThat(values).doesNotContain("other-owner"));
        assertThat(filtered.keys()).containsExactly("purpose");
        assertThat(filtered.values().get("purpose")).containsExactly("simulation");
    }

    @Test
    void dashboardSummaryUsesOwnerScopedJobsAndRealTopologyCounts() {
        UUID owner = createUser("summary-owner");
        UUID anotherOwner = createUser("summary-other");
        createJob(owner, "summary-running", "eu", EUROPE_CLUSTER, "RUNNING", null);
        createJob(owner, "summary-failed", "eu", EUROPE_CLUSTER, "FAILED", "safe failure");
        createJob(anotherOwner, "summary-private", "eu", EUROPE_CLUSTER, "RUNNING", null);
        Instant generatedAt = Instant.parse("2026-07-16T12:00:00Z");
        var service = new OperationalQueryService(
                new NamedParameterJdbcTemplate(jdbc),
                new JsonbMapper(new ObjectMapper().findAndRegisterModules()),
                new PublicPayloadSanitizer(),
                Clock.fixed(generatedAt, java.time.ZoneOffset.UTC));

        var summary = service.dashboardSummary(owner);

        assertThat(summary.totalJobs()).isEqualTo(2);
        assertThat(summary.activeJobs()).isEqualTo(1);
        assertThat(summary.terminalJobs()).isEqualTo(1);
        assertThat(summary.queuedJobs()).isZero();
        assertThat(summary.totalClusters()).isEqualTo(2);
        assertThat(summary.healthyClusters()).isEqualTo(2);
        assertThat(summary.totalWorkers()).isEqualTo(5);
        assertThat(summary.generatedAt()).isEqualTo(generatedAt);
    }

    @Test
    void notificationsAreIdempotentReadableAndOwnerScoped() {
        UUID owner = createUser("notification-owner");
        UUID anotherOwner = createUser("notification-other");
        UUID jobId = createJob(owner, "notification-job", "eu", EUROPE_CLUSTER, "SUCCEEDED", null);
        UUID eventId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO job_events(id,job_id,event_type,payload,created_at)
                VALUES (?,?,'attempt.completed','{}'::jsonb,now())
                """, eventId, jobId);
        var service = new com.pulsegrid.controlplane.notifications.NotificationService(
                new NamedParameterJdbcTemplate(jdbc), Clock.systemUTC());

        service.projectJobEvents();
        service.projectJobEvents();

        var ownerPage = service.list(owner, false, 0, 20);
        assertThat(ownerPage.items()).singleElement().satisfies(item -> {
            assertThat(item.jobId()).isEqualTo(jobId);
            assertThat(item.category()).isEqualTo("SUCCEEDED");
            assertThat(item.message()).doesNotContain("command", "environment");
        });
        assertThat(ownerPage.unreadCount()).isEqualTo(1);
        assertThat(service.list(anotherOwner, false, 0, 20).items()).isEmpty();
        assertThatThrownBy(() -> service.markRead(anotherOwner, ownerPage.items().getFirst().id()))
                .isInstanceOf(java.util.NoSuchElementException.class);
        service.markRead(owner, ownerPage.items().getFirst().id());
        assertThat(service.list(owner, false, 0, 20).unreadCount()).isZero();
        assertThatThrownBy(() -> service.delete(anotherOwner, ownerPage.items().getFirst().id()))
                .isInstanceOf(java.util.NoSuchElementException.class);
        service.delete(owner, ownerPage.items().getFirst().id());
        assertThat(service.list(owner, false, 0, 20).items()).isEmpty();

        UUID secondJobId = createJob(owner, "notification-job-two", "eu", EUROPE_CLUSTER, "SUCCEEDED", null);
        jdbc.update("""
                INSERT INTO job_events(id,job_id,event_type,payload,created_at)
                VALUES (?,?,'attempt.completed','{}'::jsonb,now())
                """, UUID.randomUUID(), secondJobId);
        service.projectJobEvents();
        assertThat(service.deleteAll(owner)).isEqualTo(1);
        assertThat(service.list(owner, false, 0, 20).items()).isEmpty();
    }

    @Test
    void schedulerPoliciesPersistAuditAndRejectStaleRevision() {
        UUID requester = createUser("policy-requester");
        var service = new com.pulsegrid.controlplane.scheduler.policy.RuntimeSchedulerPolicyService(
                new NamedParameterJdbcTemplate(jdbc), Clock.systemUTC());
        long initialRevision = service.get().revision();

        var updated = service.update(requester, initialRevision, "priority-aging", "best-fit", "spread");

        assertThat(updated.revision()).isEqualTo(initialRevision + 1);
        assertThat(service.get().jobPolicy()).isEqualTo("priority-aging");
        assertThat(service.get().localPolicy()).isEqualTo("spread");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM administrative_operations WHERE requester_id=? AND operation_type='SCHEDULER_POLICY_UPDATE'", Integer.class, requester)).isEqualTo(1);
        assertThatThrownBy(() -> service.update(requester, initialRevision, "fifo", "best-fit", "least-loaded"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("revision changed");
    }

    @Test
    void workerRestartPersistsCommandAndRequiresANewSessionBeforeSuccess() {
        UUID requester = createUser("restart-requester");
        UUID baselineSession = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-16T14:00:00Z");
        jdbc.update("UPDATE workers SET status='READY',worker_session_id=?,last_seen_at=? WHERE id=?",
                baselineSession, java.sql.Timestamp.from(now), EUROPE_WORKER);
        var workerRegistry = org.mockito.Mockito.mock(
                com.pulsegrid.controlplane.cluster.registry.WorkerRegistry.class);
        var service = new com.pulsegrid.controlplane.operator.WorkerRestartOperationService(
                new NamedParameterJdbcTemplate(jdbc),
                new JsonbMapper(new ObjectMapper().findAndRegisterModules()),
                Clock.fixed(now, java.time.ZoneOffset.UTC),
                workerRegistry,
                org.mockito.Mockito.mock(com.pulsegrid.controlplane.cluster.configuration.LocalTopologyStore.class));

        var operation = service.restart(requester, EUROPE_WORKER);

        assertThat(operation.state()).isEqualTo("RUNNING");
        org.mockito.Mockito.verify(workerRegistry).fenceForRestart(EUROPE_WORKER, baselineSession);
        assertThat(jdbc.queryForObject("SELECT status FROM workers WHERE id=?", String.class, EUROPE_WORKER)).isEqualTo("RESTART_QUEUED");
        var statusStore = new com.pulsegrid.controlplane.cluster.registry.WorkerStatusStore(
                new NamedParameterJdbcTemplate(jdbc),
                new SqlLoader(new org.springframework.core.io.DefaultResourceLoader()),
                Clock.fixed(now.plusSeconds(1), java.time.ZoneOffset.UTC));
        statusStore.persistHeartbeat(new com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot(
                EUROPE_WORKER,
                baselineSession,
                EUROPE_CLUSTER,
                "worker-eu-a",
                "eu",
                2,
                com.pulsegrid.common.domain.WorkerStatus.RESTARTING,
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                java.util.Map.of(),
                now.plusSeconds(1),
                now.plusSeconds(1)
        ), true);
        assertThat(jdbc.queryForObject("SELECT status FROM workers WHERE id=?", String.class, EUROPE_WORKER))
                .isEqualTo("RESTARTING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE aggregate_id=? AND event_type='command.worker.restart'", Integer.class, EUROPE_WORKER)).isEqualTo(1);
        service.finish();
        assertThat(service.get(operation.id()).state()).isEqualTo("RUNNING");
        jdbc.update("UPDATE workers SET status='READY',worker_session_id=?,last_seen_at=? WHERE id=?",
                UUID.randomUUID(), java.sql.Timestamp.from(now.plusSeconds(1)), EUROPE_WORKER);
        service.finish();
        assertThat(service.get(operation.id()).state()).isEqualTo("SUCCEEDED");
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

    private void setTags(UUID userId, String name, String tags) {
        jdbc.update("UPDATE job_submissions SET tags=?::jsonb WHERE user_id=? AND name=?", tags, userId, name);
    }
}
