package com.pulsegrid.controlplane.admission;

import com.pulsegrid.controlplane.admission.policy.JobAdmissionPolicy;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import com.pulsegrid.controlplane.support.JobSubmissionRequests;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobAdmissionControllerTest {

    @Test
    void aggregatesViolationsFromEveryPolicy() {
        JobAdmissionPolicy first = request -> List.of(
                new AdmissionViolation("preferredRegion", "UNKNOWN_REGION", "Unknown region.")
        );
        JobAdmissionPolicy second = request -> List.of(
                new AdmissionViolation("requestedCpu", "CPU_TOO_LARGE", "CPU request is too large.")
        );
        JobAdmissionController controller = new JobAdmissionController(List.of(first, second));

        JobAdmissionResult result = controller.evaluate(JobSubmissionRequests.valid());

        assertThat(result.accepted()).isFalse();
        assertThat(result.violations())
                .extracting(AdmissionViolation::code)
                .containsExactly("UNKNOWN_REGION", "CPU_TOO_LARGE");
    }

    @Test
    void acceptsWhenEveryPolicyReturnsNoViolations() {
        JobAdmissionController controller = new JobAdmissionController(List.of(request -> List.of()));

        assertThat(controller.evaluate(JobSubmissionRequests.valid()).accepted()).isTrue();
    }

    @Test
    void throwsStructuredExceptionWhenAdmissionFails() {
        JobAdmissionPolicy rejectingPolicy = request -> List.of(
                new AdmissionViolation("timeoutSeconds", "TIMEOUT_LIMIT_EXCEEDED", "Timeout is too large.")
        );
        JobAdmissionController controller = new JobAdmissionController(List.of(rejectingPolicy));
        JobSubmissionRequest request = JobSubmissionRequests.valid();

        assertThatThrownBy(() -> controller.requireAccepted(request))
                .isInstanceOf(InvalidJobSubmissionException.class)
                .satisfies(exception -> assertThat(((InvalidJobSubmissionException) exception).violations())
                        .hasSize(1));
    }
}
