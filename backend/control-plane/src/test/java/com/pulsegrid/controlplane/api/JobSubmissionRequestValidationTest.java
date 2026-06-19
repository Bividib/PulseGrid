package com.pulsegrid.controlplane.api;

import com.pulsegrid.common.domain.RegionMode;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JobSubmissionRequestValidationTest {
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void reportsRequestLocalStructuralErrors() {
        JobSubmissionRequest request = new JobSubmissionRequest(
                null,
                " ",
                "",
                "",
                Map.of(),
                null,
                RegionMode.ANY,
                0,
                0,
                -1,
                11,
                0,
                -1,
                0,
                null,
                Map.of()
        );

        assertThat(validator.validate(request))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains(
                        "name",
                        "image",
                        "command",
                        "requestedCpu",
                        "requestedMemoryMb",
                        "requestedVramMb",
                        "priority",
                        "timeoutSeconds",
                        "maxRetries",
                        "estimatedRuntimeSeconds"
                );
    }
}
