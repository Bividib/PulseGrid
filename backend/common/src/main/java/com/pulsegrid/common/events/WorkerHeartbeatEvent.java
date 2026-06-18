package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.Map;

public record WorkerHeartbeatEvent(
        String workerId,
        String region,
        long heartbeatSequence,
        String status,
        int availableCpu,
        int availableMemoryMb,
        Integer availableVramMb,
        String runningAttemptId,
        Map<String, String> tags,
        Instant observedAt
) {
}

