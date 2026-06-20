package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record WorkerSnapshot(
        UUID workerId,
        UUID workerSessionId,
        UUID clusterId,
        String workerName,
        String region,
        long heartbeatSequence,
        WorkerStatus status,
        int totalCpu,
        int totalMemoryMb,
        Integer totalVramMb,
        int availableCpu,
        int availableMemoryMb,
        Integer availableVramMb,
        String runningAttemptId,
        Map<String, String> tags,
        Instant observedAt,
        Instant receivedAt
) {
    public static WorkerSnapshot configured(ConfiguredWorker worker) {
        return new WorkerSnapshot(
                worker.workerId(),
                null,
                worker.clusterId(),
                worker.workerName(),
                worker.region(),
                0,
                worker.status(),
                worker.totalCpu(),
                worker.totalMemoryMb(),
                worker.totalVramMb(),
                worker.totalCpu(),
                worker.totalMemoryMb(),
                worker.totalVramMb(),
                null,
                Map.copyOf(worker.tags()),
                null,
                null
        );
    }
}
