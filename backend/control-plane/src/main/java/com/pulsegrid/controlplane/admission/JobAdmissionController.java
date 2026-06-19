package com.pulsegrid.controlplane.admission;

import com.pulsegrid.controlplane.admission.policy.JobAdmissionPolicy;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class JobAdmissionController {
    private final List<JobAdmissionPolicy> policies;

    public JobAdmissionController(List<JobAdmissionPolicy> policies) {
        this.policies = new ArrayList<>(policies);
        AnnotationAwareOrderComparator.sort(this.policies);
    }

    public JobAdmissionResult evaluate(JobSubmissionRequest request) {
        List<AdmissionViolation> violations = policies.stream()
                .flatMap(policy -> policy.evaluate(request).stream())
                .toList();
        return JobAdmissionResult.from(violations);
    }

    public void requireAccepted(JobSubmissionRequest request) {
        JobAdmissionResult result = evaluate(request);
        if (!result.accepted()) {
            throw new InvalidJobSubmissionException(result.violations());
        }
    }
}
