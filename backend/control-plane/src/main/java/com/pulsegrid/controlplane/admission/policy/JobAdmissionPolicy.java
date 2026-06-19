package com.pulsegrid.controlplane.admission.policy;

import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;

import java.util.List;

public interface JobAdmissionPolicy {
    List<AdmissionViolation> evaluate(JobSubmissionRequest request);
}
