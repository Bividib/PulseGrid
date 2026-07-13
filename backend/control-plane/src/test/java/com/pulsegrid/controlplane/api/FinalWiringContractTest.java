package com.pulsegrid.controlplane.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FinalWiringContractTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void sharedErrorEnvelopeUsesStableFinalFieldNames() throws Exception {
        ApiErrorResponse response = new ApiErrorResponse(
                "auth.invalid_credentials",
                "Email or password is incorrect.",
                Map.of("email", "Email or password is incorrect."),
                "request-123"
        );

        assertThat(objectMapper.readTree(objectMapper.writeValueAsBytes(response)).propertyStream()
                .map(Map.Entry::getKey))
                .containsExactlyInAnyOrder("code", "message", "fieldErrors", "requestId");
    }

    @Test
    void publicSubmissionContractNeverAcceptsOwnership() {
        assertThat(Arrays.stream(JobSubmissionRequest.class.getRecordComponents())
                .map(RecordComponent::getName))
                .doesNotContain("userId");
    }
}
