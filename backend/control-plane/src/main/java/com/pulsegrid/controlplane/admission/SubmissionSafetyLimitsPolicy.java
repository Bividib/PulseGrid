package com.pulsegrid.controlplane.admission;

import com.pulsegrid.controlplane.admission.policy.JobAdmissionPolicy;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@Order(0)
public class SubmissionSafetyLimitsPolicy implements JobAdmissionPolicy {
    private final AdmissionProperties properties;

    public SubmissionSafetyLimitsPolicy(AdmissionProperties properties) {
        this.properties = properties;
    }

    @Override
    public List<AdmissionViolation> evaluate(JobSubmissionRequest request) {
        List<AdmissionViolation> violations = new ArrayList<>();

        if (request.timeoutSeconds() > properties.maxTimeoutSeconds()) {
            violations.add(new AdmissionViolation(
                    "timeoutSeconds",
                    "TIMEOUT_LIMIT_EXCEEDED",
                    "Timeout must not exceed " + properties.maxTimeoutSeconds() + " seconds."
            ));
        }
        if (request.maxRetries() > properties.maxRetries()) {
            violations.add(new AdmissionViolation(
                    "maxRetries",
                    "RETRY_LIMIT_EXCEEDED",
                    "Max retries must not exceed " + properties.maxRetries() + "."
            ));
        }

        return violations;
    }
}
