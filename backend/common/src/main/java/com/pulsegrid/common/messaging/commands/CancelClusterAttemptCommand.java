package com.pulsegrid.common.messaging.commands;

import java.util.Objects;
import java.util.UUID;

public record CancelClusterAttemptCommand(
        UUID jobId,
        UUID attemptId,
        String region,
        int assignmentGeneration,
        String fencingToken,
        String reason
) {
    public CancelClusterAttemptCommand {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(attemptId, "attemptId");
        region = requireText(region, "region");
        fencingToken = requireText(fencingToken, "fencingToken");
        reason = requireText(reason, "reason");
        if (assignmentGeneration < 1) {
            throw new IllegalArgumentException("assignmentGeneration must be positive.");
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank.");
        }
        return value;
    }
}
