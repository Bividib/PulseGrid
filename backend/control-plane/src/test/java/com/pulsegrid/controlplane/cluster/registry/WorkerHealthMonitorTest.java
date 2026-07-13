package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkerHealthMonitorTest {
    private final WorkerRegistry workerRegistry = mock(WorkerRegistry.class);
    private final WorkerStatusWriter workerStatusWriter = mock(WorkerStatusWriter.class);
    private final WorkerHealthMonitor monitor = new WorkerHealthMonitor(workerRegistry, workerStatusWriter);

    @Test
    void persistsEveryStaleWorkerTransition() {
        WorkerSnapshot first = snapshot("20000000-0000-0000-0000-000000000001");
        WorkerSnapshot second = snapshot("20000000-0000-0000-0000-000000000002");
        when(workerRegistry.markStaleWorkers()).thenReturn(List.of(first, second));

        monitor.checkWorkerHealth();

        verify(workerStatusWriter).persistHeartbeat(first, true);
        verify(workerStatusWriter).persistHeartbeat(second, true);
    }

    @Test
    void doesNotPersistWhenNoWorkerTransitioned() {
        when(workerRegistry.markStaleWorkers()).thenReturn(List.of());

        monitor.checkWorkerHealth();

        verifyNoInteractions(workerStatusWriter);
    }

    private WorkerSnapshot snapshot(String workerId) {
        return new WorkerSnapshot(
                UUID.fromString(workerId),
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                1,
                WorkerStatus.SUSPECT,
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                Map.of("tier", "small"),
                Instant.parse("2026-06-20T12:00:00Z"),
                Instant.parse("2026-06-20T12:00:00Z")
        );
    }
}
