package com.pulsegrid.common.messaging.commands;

import java.util.Objects;
import java.time.Instant;
import java.util.UUID;

public record CancelWorkerAttemptCommand(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        UUID workerId,
        String workerName,
        String region,
        int assignmentGeneration,
        String fencingToken,
        String reason,
        Instant issuedAt
) {
    public CancelWorkerAttemptCommand {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(workerId, "workerId");
        workerName = requireText(workerName, "workerName");
        region = requireText(region, "region");
        fencingToken = requireText(fencingToken, "fencingToken");
        reason = requireText(reason, "reason");
        Objects.requireNonNull(issuedAt, "issuedAt");
        if (assignmentGeneration < 1) {
            throw new IllegalArgumentException("assignmentGeneration must be positive.");
        }
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be positive.");
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank.");
        }
        return value;
    }
}
