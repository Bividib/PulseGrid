package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.UUID;

public record WorkerActiveAttempt(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        String executionId,
        String image,
        int requestedCpu,
        int requestedMemoryMb,
        Integer requestedVramMb,
        Instant startedAt
) {
}
