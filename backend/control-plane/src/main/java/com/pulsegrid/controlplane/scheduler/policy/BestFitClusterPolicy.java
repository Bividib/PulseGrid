package com.pulsegrid.controlplane.scheduler.policy;

import com.pulsegrid.common.domain.ClusterStatus;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
public final class BestFitClusterPolicy implements GlobalClusterSelectionPolicy {

    @Override
    public Optional<ClusterChoice> chooseCluster(JobCandidate job, List<ClusterCandidate> candidateClusters) {
        return candidateClusters.stream()
                .filter(cluster -> cluster.status() == ClusterStatus.HEALTHY)
                .filter(ClusterCandidate::capacityFresh)
                .filter(cluster -> job.regionConstraint().allows(cluster.region()))
                .filter(cluster -> cluster.availableResources().fits(job.resources()))
                .filter(cluster -> cluster.workerAvailableResources().fits(job.resources()))
                .min(bestFitOrder(job))
                .map(cluster -> new ClusterChoice(cluster.clusterId(), cluster.region()));
    }

    private Comparator<ClusterCandidate> bestFitOrder(JobCandidate job) {
        return Comparator
                .comparing((ClusterCandidate cluster) -> !job.regionConstraint().prefers(cluster.region()))
                .thenComparingInt(cluster -> cluster.availableResources().remainingCpuAfter(job.resources()))
                .thenComparingInt(cluster -> cluster.availableResources().remainingMemoryMbAfter(job.resources()))
                .thenComparingInt(ClusterCandidate::queueDepth)
                .thenComparing(ClusterCandidate::region)
                .thenComparing(ClusterCandidate::clusterId);
    }
}
