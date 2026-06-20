package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record JobQueuedEvent(
        UUID submissionId,
        UUID jobId,
        Instant queuedAt
) {
    public JobQueuedEvent {
        Objects.requireNonNull(submissionId, "submissionId");
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(queuedAt, "queuedAt");
    }
}
