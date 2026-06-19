package com.pulsegrid.controlplane.admission.policy;

import java.util.ArrayList;
import java.util.List;

import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;

public class CapacityPolicy implements JobAdmissionPolicy {

    @Override
    public List<AdmissionViolation> evaluate(JobSubmissionRequest request) {

        List<AdmissionViolation> violations = new ArrayList<>(); 

        
        // TODO Auto-generated method stub
        return violations; 
    }

    
    
}
