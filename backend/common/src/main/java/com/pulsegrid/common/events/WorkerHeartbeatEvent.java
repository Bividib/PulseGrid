package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record WorkerHeartbeatEvent(
        UUID workerId,
        UUID workerSessionId,
        String workerName,
        String region,
        long heartbeatSequence,
        String status,
        int totalCpu,
        int totalMemoryMb,
        Integer totalVramMb,
        int availableCpu,
        int availableMemoryMb,
        Integer availableVramMb,
        String runningAttemptId,
        Map<String, String> tags,
        Instant observedAt
) {
}

