package com.pulsegrid.controlplane.jobs;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record JobEventView(
        UUID eventId,
        UUID jobId,
        UUID attemptId,
        String eventType,
        Map<String, Object> payload,
        Instant createdAt
) {
}
