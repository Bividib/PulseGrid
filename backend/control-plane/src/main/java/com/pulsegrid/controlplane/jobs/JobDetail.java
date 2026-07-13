package com.pulsegrid.controlplane.jobs;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record JobDetail(
        UUID id, UUID submissionId, String name, String image, String command,
        Map<String,String> redactedEnvironment, Set<String> sensitiveEnvironmentKeys, Map<String,String> tags,
        String preferredRegion, String regionMode, int requestedCpu, int requestedMemoryMb, Integer requestedVramMb,
        int priority, int timeoutSeconds, int maxRetries, Integer estimatedRuntimeSeconds, Instant scheduledFor, Instant deadlineAt,
        String status, int retryCount, Instant nextRetryAt, Instant createdAt, Instant queuedAt, Instant routedAt,
        Instant startedAt, Instant finishedAt, String lastError,
        UUID currentAttemptId, String currentAttemptStatus, UUID clusterId, String clusterName, String actualRegion,
        UUID workerId, String workerName
) {}
