package com.pulsegrid.controlplane.projection;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class UiProjectionService {
    public UiJobEvent toUiEvent(JobEventProjectionRow row) {
        return new UiJobEvent(
                "job-event",
                row.eventId(),
                row.eventType(),
                row.jobId(),
                row.attemptId(),
                row.jobStatus(),
                row.attemptStatus(),
                row.jobName(),
                message(row),
                sanitizePayload(row.payload()),
                row.createdAt()
        );
    }

    private String message(JobEventProjectionRow row) {
        Map<String, Object> payload = row.payload() == null ? Map.of() : row.payload();
        return switch (row.eventType()) {
            case "job.routed" -> "Job routed to a regional cluster.";
            case "attempt.assigned" -> "Attempt assigned to a worker.";
            case "attempt.started" -> "Worker started the attempt.";
            case "attempt.completed" -> "Attempt completed successfully.";
            case "attempt.failed" -> reason(payload, "Attempt failed.");
            case "attempt.timed_out" -> reason(payload, "Attempt timed out.");
            case "attempt.cancelled" -> reason(payload, "Attempt cancelled.");
            case "attempt.lost" -> reason(payload, "Attempt was marked lost.");
            case "attempt.placement_rejected" -> reason(payload, "Placement was rejected.");
            case "job.retrying" -> "Job will retry when its backoff delay expires.";
            case "job.dead_lettered" -> reason(payload, "Job moved to the dead letter state.");
            default -> row.eventType();
        };
    }

    private String reason(Map<String, Object> payload, String fallback) {
        Object reason = payload.get("failureReason");
        if (reason == null) {
            reason = payload.get("reason");
        }
        if (reason instanceof String text && !text.isBlank()) {
            return text;
        }
        return fallback;
    }

    private Map<String, Object> sanitizePayload(Map<String, Object> payload) {
        Map<String, Object> sanitized = new LinkedHashMap<>(payload == null ? Map.of() : payload);
        sanitized.remove("fencingToken");
        sanitized.remove("assignmentGeneration");
        return sanitized;
    }
}
