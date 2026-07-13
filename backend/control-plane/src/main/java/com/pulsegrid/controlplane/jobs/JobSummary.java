package com.pulsegrid.controlplane.jobs;

import java.time.Instant;
import java.util.UUID;

public record JobSummary(
        UUID id, String name, String image, String command, String status, int priority,
        String preferredRegion, String regionMode,
        Instant createdAt, Instant queuedAt, Instant routedAt, Instant startedAt, Instant finishedAt,
        UUID currentAttemptId, String currentAttemptStatus,
        UUID clusterId, String clusterName, String actualRegion,
        UUID workerId, String workerName,
        int retryCount, Instant nextRetryAt, String lastError
) {}
