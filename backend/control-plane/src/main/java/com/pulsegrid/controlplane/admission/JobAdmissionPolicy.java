package com.pulsegrid.controlplane.admission;

import com.pulsegrid.controlplane.api.JobSubmissionRequest;

import java.util.List;

public interface JobAdmissionPolicy {
    List<AdmissionViolation> evaluate(JobSubmissionRequest request);
}
