package com.pulsegrid.controlplane.scheduler.policy;

import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
public final class FifoJobSelectionPolicy implements GlobalJobSelectionPolicy {
    private static final Comparator<JobCandidate> FIFO_ORDER = Comparator
            .comparing(JobCandidate::queuedAt)
            .thenComparing(JobCandidate::jobId);

    @Override
    public Optional<JobCandidate> chooseJob(List<JobCandidate> eligibleJobs) {
        return eligibleJobs.stream().min(FIFO_ORDER);
    }
}
