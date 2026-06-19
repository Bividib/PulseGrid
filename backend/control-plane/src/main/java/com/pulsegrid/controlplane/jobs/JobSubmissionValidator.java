package com.pulsegrid.controlplane.jobs;

import com.pulsegrid.controlplane.api.JobController.JobSubmissionRequest;
import org.springframework.stereotype.Component;

@Component
public class JobSubmissionValidator {
    
    public boolean validate(JobSubmissionRequest request) {
        /*
        Is the Docker image allowed?
        Are CPU/RAM requests valid?
        Is region_mode valid?
        Does requested region exist?
        Is requested CPU/RAM impossible for any known cluster?
        Does user exceed quota?
        Is max_retries reasonable?
        Is timeout_seconds reasonable?
        */
        return true; 
    }
}
