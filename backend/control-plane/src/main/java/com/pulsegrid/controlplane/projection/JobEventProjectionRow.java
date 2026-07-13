package com.pulsegrid.controlplane.projection;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record JobEventProjectionRow(
        UUID ownerId,
        UUID eventId,
        String eventType,
        UUID jobId,
        UUID attemptId,
        String jobStatus,
        String attemptStatus,
        String jobName,
        Map<String, Object> payload,
        Instant createdAt
) {
    public JobEventCursor cursor() {
        return new JobEventCursor(eventId, createdAt);
    }
}
