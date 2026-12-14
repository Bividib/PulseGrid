package com.pulsegrid.controlplane.scheduler.policy;

import com.pulsegrid.common.domain.ClusterStatus;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Distributes jobs towards feasible clusters with the most post-placement
 * capacity, reducing workload concentration compared with best-fit packing.
 */
public final class SpreadClusterPolicy implements GlobalClusterSelectionPolicy {

    @Override
    public Optional<ClusterChoice> chooseCluster(JobCandidate job, List<ClusterCandidate> candidateClusters) {
        return candidateClusters.stream()
                .filter(cluster -> cluster.status() == ClusterStatus.HEALTHY)
                .filter(ClusterCandidate::capacityFresh)
                .filter(cluster -> job.regionConstraint().allows(cluster.region()))
                .filter(cluster -> cluster.availableResources().fits(job.resources()))
                .filter(cluster -> cluster.workerAvailableResources().fits(job.resources()))
                .min(spreadOrder(job))
                .map(cluster -> new ClusterChoice(cluster.clusterId(), cluster.region()));
    }

    private Comparator<ClusterCandidate> spreadOrder(JobCandidate job) {
        return Comparator
                .comparing((ClusterCandidate cluster) -> !job.regionConstraint().prefers(cluster.region()))
                .thenComparing(Comparator.comparingInt(
                        (ClusterCandidate cluster) -> cluster.availableResources().remainingCpuAfter(job.resources())
                ).reversed())
                .thenComparing(Comparator.comparingInt(
                        (ClusterCandidate cluster) -> cluster.availableResources().remainingMemoryMbAfter(job.resources())
                ).reversed())
                .thenComparingInt(ClusterCandidate::queueDepth)
                .thenComparing(ClusterCandidate::region)
                .thenComparing(ClusterCandidate::clusterId);
    }
}
