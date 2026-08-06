package com.pulsegrid.controlplane.projection;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UiProjectionServiceTest {
    private final UiProjectionService service = new UiProjectionService(new PublicPayloadSanitizer());

    @Test
    void removesInternalAssignmentFieldsFromUiPayload() {
        UUID eventId = UUID.fromString("90000000-0000-0000-0000-000000000001");
        UUID jobId = UUID.fromString("30000000-0000-0000-0000-000000000001");
        UUID attemptId = UUID.fromString("40000000-0000-0000-0000-000000000001");

        UiJobEvent event = service.toUiEvent(new JobEventProjectionRow(
                UUID.randomUUID(),
                eventId,
                "attempt.assigned",
                jobId,
                attemptId,
                "SCHEDULED",
                "ASSIGNED",
                "demo-job",
                Map.of(
                        "workerName", "worker-eu-a",
                        "fencingToken", "secret",
                        "assignmentGeneration", 3
                ),
                Instant.parse("2026-06-20T12:00:00Z")
        ));

        assertThat(event.kind()).isEqualTo("job-event");
        assertThat(event.message()).isEqualTo("Attempt assigned to a worker.");
        assertThat(event.payload()).containsEntry("workerName", "worker-eu-a");
        assertThat(event.payload()).doesNotContainKeys("fencingToken", "assignmentGeneration");
    }

    @Test
    void doesNotExposeRawFailureReasonAsHumanMessage() {
        UiJobEvent event = service.toUiEvent(new JobEventProjectionRow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "attempt.failed",
                UUID.randomUUID(),
                UUID.randomUUID(),
                "DEAD_LETTER",
                "FAILED",
                "demo-job",
                Map.of("failureReason", "Container exited with code 2."),
                Instant.parse("2026-06-20T12:00:00Z")
        ));

        assertThat(event.message()).isEqualTo("Attempt failed.");
        assertThat(event.payload()).doesNotContainKey("failureReason");
    }

    @Test
    void presentsRetryExhaustionAsAPlainFailure() {
        UiJobEvent event = service.toUiEvent(new JobEventProjectionRow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "job.dead_lettered",
                UUID.randomUUID(),
                UUID.randomUUID(),
                "DEAD_LETTER",
                "FAILED",
                "demo-job",
                Map.of("retryCount", 1, "maxRetries", 1),
                Instant.parse("2026-06-20T12:00:00Z")
        ));

        assertThat(event.message()).isEqualTo("Job failed after exhausting its retry allowance.");
        assertThat(event.message()).doesNotContainIgnoringCase("dead letter");
    }
}
