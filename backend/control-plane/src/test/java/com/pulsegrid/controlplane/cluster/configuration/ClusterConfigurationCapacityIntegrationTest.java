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

    @TestConfiguration
    static class ClockConfiguration {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }
}
