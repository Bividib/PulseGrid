package com.pulsegrid.controlplane.admission;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SubmissionSafetyLimitsPolicyTest {
    private final SubmissionSafetyLimitsPolicy policy =
            new SubmissionSafetyLimitsPolicy(new AdmissionProperties(3600, 3));

    @Test
    void reportsTimeoutAndRetryViolationsTogether() {
        JobSubmissionRequest request = requestWithLimits(3601, 4);

        assertThat(policy.evaluate(request))
                .extracting(AdmissionViolation::code)
                .containsExactly("TIMEOUT_LIMIT_EXCEEDED", "RETRY_LIMIT_EXCEEDED");
    }

    @Test
    void acceptsValuesAtConfiguredLimits() {
        assertThat(policy.evaluate(requestWithLimits(3600, 3))).isEmpty();
    }

    private JobSubmissionRequest requestWithLimits(int timeoutSeconds, int maxRetries) {
        return new JobSubmissionRequest(
                null,
                "Test",
                "python:3.11",
                "python test.py",
                Map.of(),
                null,
                RegionMode.ANY,
                1,
                512,
                null,
                0,
                timeoutSeconds,
                maxRetries,
                null,
                null,
                Map.of()
        );
    }
}
