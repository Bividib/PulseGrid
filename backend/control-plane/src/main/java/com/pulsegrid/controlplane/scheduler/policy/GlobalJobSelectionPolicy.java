package com.pulsegrid.controlplane.scheduler.policy;

import java.util.List;
import java.util.Optional;

public interface GlobalJobSelectionPolicy {
    Optional<JobCandidate> chooseJob(List<JobCandidate> eligibleJobs);
}
