package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AttemptFailedEvent(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        UUID workerId,
        String workerName,
        String region,
        int assignmentGeneration,
        String fencingToken,
        Integer exitCode,
        String failureReason,
        String stdoutPath,
        String stderrPath,
        String artifactDir,
        Instant finishedAt
) {
    public AttemptFailedEvent {
        AttemptStartedEvent.requireIdentity(
                jobId, attemptId, attemptNumber, workerId, workerName, region, assignmentGeneration, fencingToken
        );
        failureReason = AttemptStartedEvent.requireText(failureReason, "failureReason");
        Objects.requireNonNull(finishedAt, "finishedAt");
    }
}
