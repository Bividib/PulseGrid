package com.pulsegrid.controlplane.cluster.placement;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LeastLoadedWorkerPolicyTest {
    private final LeastLoadedWorkerPolicy policy = new LeastLoadedWorkerPolicy();

    @Test
    void filtersUnavailableWorkersBeforeChoosing() {
        WorkerPlacementRequest request = request(ResourceProfile.of(2, 1024, null));

        assertThat(policy.chooseWorker(request, List.of(
                worker("00000000-0000-0000-0000-000000000001", WorkerStatus.OFFLINE, 8, 8192, null, 0),
                worker("00000000-0000-0000-0000-000000000002", WorkerStatus.SUSPECT, 8, 8192, null, 0),
                worker("00000000-0000-0000-0000-000000000003", WorkerStatus.DRAINING, 8, 8192, null, 0),
                worker("00000000-0000-0000-0000-000000000004", WorkerStatus.HEALTHY, 1, 8192, null, 0)
        ))).isEmpty();
    }

    @Test
    void choosesWorkerWithFewestRunningAttempts() {
        WorkerPlacementRequest request = request(ResourceProfile.of(2, 1024, null));

        assertThat(policy.chooseWorker(request, List.of(
                worker("00000000-0000-0000-0000-000000000001", WorkerStatus.HEALTHY, 8, 8192, null, 1),
                worker("00000000-0000-0000-0000-000000000002", WorkerStatus.HEALTHY, 4, 4096, null, 0)
        ))).contains(new WorkerChoice(UUID.fromString("00000000-0000-0000-0000-000000000002"), "worker-0002"));
    }

    private WorkerPlacementRequest request(ResourceProfile resources) {
        return new WorkerPlacementRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                UUID.randomUUID(),
                "eu",
                "alpine:latest",
                "echo hello",
                Map.of(),
                resources,
                60,
                Map.of()
        );
    }

    private WorkerSnapshot worker(
            String workerId,
            WorkerStatus status,
            int cpu,
            int memoryMb,
            Integer vramMb,
            int runningAttempts
    ) {
        Instant now = Instant.parse("2026-06-20T12:00:00Z");
        UUID id = UUID.fromString(workerId);
        return new WorkerSnapshot(
                id,
                UUID.randomUUID(),
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "worker-" + workerId.substring(workerId.length() - 4),
                "eu",
                1,
                status,
                cpu,
                memoryMb,
                vramMb,
                cpu,
                memoryMb,
                vramMb,
                runningAttempts == 0 ? null : UUID.randomUUID().toString(),
                Map.of(),
                now,
                now
        );
    }
}
