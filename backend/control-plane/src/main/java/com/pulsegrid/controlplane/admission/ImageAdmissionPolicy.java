package com.pulsegrid.controlplane.admission;

import com.pulsegrid.common.security.AllowedImagePolicy;
import com.pulsegrid.controlplane.admission.policy.JobAdmissionPolicy;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import java.util.List;

@Component @Order(1)
public class ImageAdmissionPolicy implements JobAdmissionPolicy {
    private final AllowedImagePolicy policy;
    public ImageAdmissionPolicy(@Value("${pulsegrid.execution.allowed-image-patterns:}") String patterns) { policy=new AllowedImagePolicy(patterns); }
    @Override public List<AdmissionViolation> evaluate(JobSubmissionRequest request) {
        return policy.allows(request.image()) ? List.of() : List.of(new AdmissionViolation("image","IMAGE_NOT_ALLOWED","Image is not allowed by the execution policy."));
    }
}
