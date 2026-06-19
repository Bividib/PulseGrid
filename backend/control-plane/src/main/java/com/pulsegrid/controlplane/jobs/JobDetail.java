package com.pulsegrid.controlplane.jobs;

import java.time.Instant;
import java.util.UUID;

public record JobDetail(
        UUID id,
        UUID submissionId,
        String name,
        String image,
        String command,
        String preferredRegion,
        String regionMode,
        int requestedCpu,
        int requestedMemoryMb,
        Integer requestedVramMb,
        int priority,
        int timeoutSeconds,
        int maxRetries,
        Instant scheduledFor,
        String status,
        int retryCount,
        Instant nextRetryAt,
        Instant queuedAt,
        Instant routedAt,
        Instant startedAt,
        Instant finishedAt,
        String lastError
) {
}
