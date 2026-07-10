package com.pulsegrid.controlplane.projection;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record UiJobEvent(
        String kind,
        UUID eventId,
        String eventType,
        UUID jobId,
        UUID attemptId,
        String jobStatus,
        String attemptStatus,
        String jobName,
        String message,
        Map<String, Object> payload,
        Instant createdAt
) {
}
