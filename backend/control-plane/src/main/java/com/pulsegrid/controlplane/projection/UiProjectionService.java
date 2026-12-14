package com.pulsegrid.controlplane.projection;

import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class UiProjectionService {
    private final PublicPayloadSanitizer payloadSanitizer;

    public UiProjectionService(PublicPayloadSanitizer payloadSanitizer) {
        this.payloadSanitizer = payloadSanitizer;
    }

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
                payloadSanitizer.sanitize(row.payload()),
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
            case "attempt.failed" -> "Attempt failed.";
            case "attempt.timed_out" -> "Attempt timed out.";
            case "attempt.cancelled" -> "Attempt cancelled.";
            case "attempt.lost" -> "Attempt was marked lost.";
            case "attempt.placement_rejected" -> "Placement was rejected.";
            case "job.retrying" -> "Job will retry when its backoff delay expires.";
            case "job.dead_lettered" -> "Job failed after exhausting its retry allowance.";
            default -> row.eventType();
        };
    }

}
