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
        assertThat(response.getBody().code()).isEqualTo("job.invalid_submission");
        assertThat(response.getBody().fieldErrors())
                .containsEntry("preferredRegion", "Unknown cluster region.")
                .containsEntry("requestedMemoryMb", "Memory request is too large.");
    }

    @Test
    void returnsStableErrorForMalformedJson() {
        ResponseEntity<ApiErrorResponse> response = handler.handleUnreadableMessage(null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("request.malformed");
    }

    @Test
    void mapsExplicitBadRequestExceptionWithoutCatchingInternalIllegalArguments() {
        ResponseEntity<ApiErrorResponse> response = handler.handleBadRequest(new BadRequestException("Log stream must be stdout or stderr."));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("request.invalid");
        assertThat(response.getBody().message()).isEqualTo("Log stream must be stdout or stderr.");
    }
}
