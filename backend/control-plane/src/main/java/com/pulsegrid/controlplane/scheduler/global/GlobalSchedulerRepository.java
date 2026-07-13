package com.pulsegrid.controlplane.scheduler.global;

import com.pulsegrid.controlplane.scheduler.policy.ClusterCandidate;
import com.pulsegrid.controlplane.scheduler.policy.ClusterChoice;
import com.pulsegrid.controlplane.scheduler.policy.JobCandidate;

import java.util.List;

public interface GlobalSchedulerRepository {
    List<JobCandidate> lockEligibleJobs();

    List<ClusterCandidate> findCandidateClusters();

    void route(JobCandidate job, ClusterChoice cluster);
}
