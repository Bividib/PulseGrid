package com.pulsegrid.controlplane.cluster.capacity;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClusterCapacityReporterTest {
    private static final UUID CLUSTER_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");

    private final WorkerRegistry workerRegistry = mock(WorkerRegistry.class);
    private final ClusterCapacitySnapshotRepository repository = mock(ClusterCapacitySnapshotRepository.class);
    private final ClusterCapacityReporter reporter = new ClusterCapacityReporter(
            workerRegistry,
            repository,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void refreshClusterPublishesFreshCapacityAfterDurableReservations() {
        when(workerRegistry.liveSnapshotsForCluster(CLUSTER_ID))
                .thenReturn(List.of(worker("a", 2, 2048, null), worker("b", 2, 2048, null)));
        when(repository.load(CLUSTER_ID))
                .thenReturn(new ClusterCapacityLoad(1, 512, 0, 1, 2));

        reporter.refreshCluster(CLUSTER_ID);

        ArgumentCaptor<ClusterCapacitySnapshot> snapshot = ArgumentCaptor.forClass(ClusterCapacitySnapshot.class);
        verify(repository).persist(snapshot.capture(), org.mockito.Mockito.eq(NOW));
        assertThat(snapshot.getValue().workerTotalCpu()).isEqualTo(4);
        assertThat(snapshot.getValue().workerTotalMemoryMb()).isEqualTo(4096);
        assertThat(snapshot.getValue().availableCpu()).isEqualTo(3);
        assertThat(snapshot.getValue().availableMemoryMb()).isEqualTo(3584);
        assertThat(snapshot.getValue().healthyWorkers()).isEqualTo(2);
        assertThat(snapshot.getValue().runningAttempts()).isEqualTo(1);
        assertThat(snapshot.getValue().queueDepth()).isEqualTo(2);
    }

    @Test
    void refreshClusterSumsVramAcrossGpuWorkersInMixedCluster() {
        when(workerRegistry.liveSnapshotsForCluster(CLUSTER_ID))
                .thenReturn(List.of(
                        worker("cpu", 2, 2048, null),
                        worker("gpu-a", 2, 4096, 8192),
                        worker("gpu-b", 1, 2048, 4096)
                ));
        when(repository.load(CLUSTER_ID))
                .thenReturn(new ClusterCapacityLoad(1, 512, 2048, 1, 2));

        reporter.refreshCluster(CLUSTER_ID);

        ArgumentCaptor<ClusterCapacitySnapshot> snapshot = ArgumentCaptor.forClass(ClusterCapacitySnapshot.class);
        verify(repository).persist(snapshot.capture(), org.mockito.Mockito.eq(NOW));
        assertThat(snapshot.getValue().availableVramMb()).isEqualTo(10240);
    }

    private WorkerSnapshot worker(String suffix, int availableCpu, int availableMemoryMb, Integer availableVramMb) {
        return new WorkerSnapshot(
                UUID.nameUUIDFromBytes(("worker-" + suffix).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                UUID.randomUUID(),
                CLUSTER_ID,
                "worker-eu-" + suffix,
                "eu",
                1,
                WorkerStatus.HEALTHY,
                2,
                2048,
                availableVramMb,
                availableCpu,
                availableMemoryMb,
                availableVramMb,
                null,
                Map.of(),
                NOW,
                NOW
        );
    }
}
