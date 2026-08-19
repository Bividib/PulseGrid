package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AttemptStartedEvent(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        UUID workerId,
        String workerName,
        String region,
        int assignmentGeneration,
        String fencingToken,
        String executionId,
        String stdoutPath,
        String stderrPath,
        String artifactDir,
        Instant startedAt
) {
    public AttemptStartedEvent {
        requireIdentity(
                jobId, attemptId, attemptNumber, workerId, workerName, region, assignmentGeneration, fencingToken
        );
        executionId = requireText(executionId, "executionId");
        stdoutPath = optionalText(stdoutPath);
        stderrPath = optionalText(stderrPath);
        artifactDir = optionalText(artifactDir);
        Objects.requireNonNull(startedAt, "startedAt");
    }

    static void requireIdentity(
            UUID jobId,
            UUID attemptId,
            int attemptNumber,
            UUID workerId,
            String workerName,
            String region,
            int assignmentGeneration,
            String fencingToken
    ) {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(workerId, "workerId");
        requireText(workerName, "workerName");
        requireText(region, "region");
        requireText(fencingToken, "fencingToken");
        if (attemptNumber < 1 || assignmentGeneration < 1) {
            throw new IllegalArgumentException("Attempt number and assignment generation must be positive.");
        }
    }

    static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank.");
        }
        return value;
    }

    private static String optionalText(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
