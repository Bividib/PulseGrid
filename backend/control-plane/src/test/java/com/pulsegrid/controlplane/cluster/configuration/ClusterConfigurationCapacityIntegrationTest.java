package com.pulsegrid.controlplane.cluster.configuration;

import com.pulsegrid.controlplane.api.BadRequestException;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ClusterConfigurationService.class, ClusterConfigurationCapacityIntegrationTest.ClockConfiguration.class})
@Testcontainers
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ClusterConfigurationCapacityIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withStartupTimeout(Duration.ofMinutes(2));

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @MockBean WorkerRegistry registry;
    @MockBean LocalTopologyStore topology;
    @MockBean LocalWorkerProcessService processes;
    @MockBean LocalWorkerMessagingProvisioner messaging;

    @Autowired ClusterConfigurationService service;
    @Autowired JdbcTemplate jdbc;

    @Test
    void concurrentWorkerReservationsCannotOverbookClusterCapacity() throws Exception {
        UUID clusterId = UUID.randomUUID();
        String region = "race-" + clusterId.toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO clusters(id,name,region,status,total_cpu,total_memory_mb,total_vram_mb,tags)
                VALUES (?, 'Capacity race cluster', ?, 'HEALTHY', 4, 4096, 0, '{}'::jsonb)
                """, clusterId, region);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var futures = java.util.stream.IntStream.range(0, 2)
                    .mapToObj(index -> executor.submit(() -> {
                        ready.countDown();
                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Concurrent capacity test did not start in time.");
                        }
                        try {
                            service.addWorker(null, clusterId, new ClusterConfigurationService.AddWorker(
                                    "capacity-worker-" + index, 3, 1024, 0, "", false));
                            return true;
                        } catch (BadRequestException rejected) {
                            return false;
                        }
                    }))
                    .toList();

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(futures.stream().map(future -> {
                try {
                    return future.get(20, TimeUnit.SECONDS);
                } catch (Exception exception) {
                    throw new AssertionError("Concurrent worker reservation failed unexpectedly.", exception);
                }
            }).toList()).containsExactlyInAnyOrder(true, false);
        }

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM workers WHERE cluster_id=? AND retired_at IS NULL",
                Integer.class, clusterId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COALESCE(sum(total_cpu), 0) FROM workers WHERE cluster_id=? AND retired_at IS NULL",
                Integer.class, clusterId)).isEqualTo(3);
    }

    @Test
    void removalDurablyRetiresWorkerBeforeCleaningExternalResources() {
        UUID clusterId = insertCluster("remove");
        UUID workerId = insertWorker(clusterId, "removable-worker");

        service.removeWorker(null, clusterId, workerId);

        assertThat(jdbc.queryForObject("SELECT retired_at IS NOT NULL FROM workers WHERE id=?",
                Boolean.class, workerId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM workers WHERE id=?", String.class, workerId))
                .isEqualTo("KILLED");
        verify(processes).stop(workerId, "removable-worker");
        verify(topology).removeWorker(workerId);
        verify(messaging).removeWorker(org.mockito.ArgumentMatchers.startsWith("remove-"),
                org.mockito.ArgumentMatchers.eq("removable-worker"));
    }

    @Test
    void removalRollsBackFenceAndDoesNotStopWorkerWhenAttemptIsActive() {
        UUID clusterId = insertCluster("busy");
        UUID workerId = insertWorker(clusterId, "busy-worker");
        insertRunningAttempt(clusterId, workerId);

        assertThatThrownBy(() -> service.removeWorker(null, clusterId, workerId))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("active job");

        assertThat(jdbc.queryForObject("SELECT retired_at IS NULL FROM workers WHERE id=?",
                Boolean.class, workerId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT routing_enabled FROM workers WHERE id=?",
                Boolean.class, workerId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM workers WHERE id=?", String.class, workerId))
                .isEqualTo("READY");
        verify(processes, never()).stop(workerId, "busy-worker");
        verify(topology, never()).removeWorker(workerId);
    }

    private UUID insertCluster(String prefix) {
        UUID clusterId = UUID.randomUUID();
        String region = prefix + "-" + clusterId.toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO clusters(id,name,region,status,total_cpu,total_memory_mb,total_vram_mb,tags)
                VALUES (?, 'Integration cluster', ?, 'HEALTHY', 4, 4096, 0, '{}'::jsonb)
                """, clusterId, region);
        return clusterId;
    }

    private UUID insertWorker(UUID clusterId, String name) {
        UUID workerId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO workers(id,cluster_id,name,status,total_cpu,total_memory_mb,total_vram_mb,
                                    tags,routing_enabled)
                VALUES (?, ?, ?, 'READY', 2, 2048, 0, '{}'::jsonb, TRUE)
                """, workerId, clusterId, name);
        return workerId;
    }

    private void insertRunningAttempt(UUID clusterId, UUID workerId) {
        UUID submissionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO job_submissions(id,user_id,name,image,command,environment,region_mode,
                                            requested_cpu,requested_memory_mb,priority,timeout_seconds,max_retries,tags)
                VALUES (?, '00000000-0000-0000-0000-000000000001', 'Busy job', 'alpine:latest',
                        'sleep 60', '{}'::jsonb, 'ANY', 1, 128, 0, 60, 0, '{}'::jsonb)
                """, submissionId);
        jdbc.update("INSERT INTO jobs(id,submission_id,status,created_at,updated_at) VALUES (?,?,'RUNNING',now(),now())",
                jobId, submissionId);
        jdbc.update("""
                INSERT INTO job_attempts(id,job_id,attempt_number,status,cluster_id,worker_id,created_at,updated_at)
                VALUES (?,?,1,'RUNNING',?,?,now(),now())
                """, attemptId, jobId, clusterId, workerId);
        jdbc.update("UPDATE jobs SET current_attempt_id=? WHERE id=?", attemptId, jobId);
    }

    @TestConfiguration
    static class ClockConfiguration {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }
}
