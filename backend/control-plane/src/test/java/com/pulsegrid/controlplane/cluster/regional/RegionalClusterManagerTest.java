package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.controlplane.cluster.capacity.ClusterCapacityReporter;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistryUpdate;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import com.pulsegrid.controlplane.cluster.registry.WorkerStatusWriter;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegionalClusterManagerTest {
    private final WorkerRegistry registry = mock(WorkerRegistry.class);
    private final WorkerStatusWriter statusWriter = mock(WorkerStatusWriter.class);
    private final ClusterCapacityReporter capacityReporter = mock(ClusterCapacityReporter.class);
    private final RegionalPlacementService placementService = mock(RegionalPlacementService.class);
    private final AttemptLifecycleRepository lifecycleRepository = mock(AttemptLifecycleRepository.class);
    private final RegionalCancellationRepository cancellationRepository = mock(RegionalCancellationRepository.class);
    private final PulseGridTransitionMetrics metrics = mock(PulseGridTransitionMetrics.class);
    private final RegionalClusterManager manager = new RegionalClusterManager(
            registry,
            statusWriter,
            capacityReporter,
            placementService,
            lifecycleRepository,
            cancellationRepository,
            metrics
    );

    @Test
    void statusTransitionIsPersisted() {
        WorkerHeartbeatEvent heartbeat = heartbeat();
        WorkerSnapshot snapshot = snapshot();
        when(registry.recordHeartbeat(heartbeat))
                .thenReturn(new WorkerRegistryUpdate(true, true, snapshot));

        manager.handleHeartbeat(heartbeat);

        verify(statusWriter).persistHeartbeat(snapshot, true);
        verify(capacityReporter).refreshCluster(snapshot.clusterId());
    }

    @Test
    void routineHeartbeatPersistsLivenessWithoutTransition() {
        WorkerHeartbeatEvent heartbeat = heartbeat();
        WorkerSnapshot snapshot = snapshot();
        when(registry.recordHeartbeat(heartbeat))
                .thenReturn(new WorkerRegistryUpdate(true, false, snapshot));

        manager.handleHeartbeat(heartbeat);

        verify(statusWriter).persistHeartbeat(snapshot, false);
        verify(capacityReporter).refreshCluster(snapshot.clusterId());
    }

    @Test
    void ignoredHeartbeatDoesNotWriteDatabaseOrCapacity() {
        WorkerHeartbeatEvent heartbeat = heartbeat();
        WorkerSnapshot snapshot = snapshot();
        when(registry.recordHeartbeat(heartbeat))
                .thenReturn(WorkerRegistryUpdate.ignored(snapshot));

        manager.handleHeartbeat(heartbeat);

        verify(statusWriter, never()).persistHeartbeat(snapshot, false);
        verify(statusWriter, never()).persistHeartbeat(snapshot, true);
        verify(capacityReporter, never()).refreshCluster(snapshot.clusterId());
    }

    private WorkerHeartbeatEvent heartbeat() {
        return new WorkerHeartbeatEvent(
                workerId(),
                sessionId(),
                "worker-eu-a",
                "eu",
                1,
                "HEALTHY",
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                Map.of(),
                Instant.parse("2026-06-20T12:00:00Z")
        );
    }

    private WorkerSnapshot snapshot() {
        Instant now = Instant.parse("2026-06-20T12:00:00Z");
        return new WorkerSnapshot(
                workerId(),
                sessionId(),
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                1,
                WorkerStatus.HEALTHY,
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                Map.of(),
                now,
                now
        );
    }

    private UUID workerId() {
        return UUID.fromString("20000000-0000-0000-0000-000000000001");
    }

    private UUID sessionId() {
        return UUID.fromString("30000000-0000-0000-0000-000000000001");
    }
}
