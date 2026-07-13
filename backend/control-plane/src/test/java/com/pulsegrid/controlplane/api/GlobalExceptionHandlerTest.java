package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.admission.InvalidJobSubmissionException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void mapsAdmissionViolationsToFieldErrors() {
        InvalidJobSubmissionException exception = new InvalidJobSubmissionException(List.of(
                new AdmissionViolation("preferredRegion", "UNKNOWN_REGION", "Unknown cluster region."),
                new AdmissionViolation("requestedMemoryMb", "MEMORY_TOO_LARGE", "Memory request is too large.")
        ));

        ResponseEntity<ApiErrorResponse> response = handler.handleInvalidSubmission(exception);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("INVALID_JOB_SUBMISSION");
        assertThat(response.getBody().fields())
                .containsEntry("preferredRegion", "Unknown cluster region.")
                .containsEntry("requestedMemoryMb", "Memory request is too large.");
    }

    @Test
    void returnsStableErrorForMalformedJson() {
        ResponseEntity<ApiErrorResponse> response = handler.handleUnreadableMessage(null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("MALFORMED_REQUEST");
    }

    @Test
    void mapsExplicitBadRequestExceptionWithoutCatchingInternalIllegalArguments() {
        ResponseEntity<ApiErrorResponse> response = handler.handleBadRequest(new BadRequestException("Log stream must be stdout or stderr."));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("INVALID_REQUEST");
        assertThat(response.getBody().message()).isEqualTo("Log stream must be stdout or stderr.");
    }
}
