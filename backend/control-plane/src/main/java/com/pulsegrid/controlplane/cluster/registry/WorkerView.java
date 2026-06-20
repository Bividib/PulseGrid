package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record WorkerView(
        UUID workerId,
        UUID workerSessionId,
        UUID clusterId,
        String workerName,
        String region,
        long heartbeatSequence,
        WorkerStatus status,
        boolean stale,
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
}
