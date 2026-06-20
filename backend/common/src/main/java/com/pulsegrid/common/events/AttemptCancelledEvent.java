package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AttemptCancelledEvent(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        UUID workerId,
        String workerName,
        String region,
        int assignmentGeneration,
        String fencingToken,
        String reason,
        Instant cancelledAt
) {
    public AttemptCancelledEvent {
        AttemptStartedEvent.requireIdentity(
                jobId, attemptId, attemptNumber, workerId, workerName, region, assignmentGeneration, fencingToken
        );
        reason = AttemptStartedEvent.requireText(reason, "reason");
        Objects.requireNonNull(cancelledAt, "cancelledAt");
    }
}
