package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AttemptCompletedEvent(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        UUID workerId,
        String workerName,
        String region,
        int assignmentGeneration,
        String fencingToken,
        int exitCode,
        String stdoutPath,
        String stderrPath,
        String artifactDir,
        Instant finishedAt
) {
    public AttemptCompletedEvent {
        AttemptStartedEvent.requireIdentity(
                jobId, attemptId, attemptNumber, workerId, workerName, region, assignmentGeneration, fencingToken
        );
        if (exitCode != 0) {
            throw new IllegalArgumentException("A completed attempt must have exit code 0.");
        }
        Objects.requireNonNull(finishedAt, "finishedAt");
    }
}
