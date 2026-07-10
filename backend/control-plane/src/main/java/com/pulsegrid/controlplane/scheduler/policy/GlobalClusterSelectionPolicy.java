package com.pulsegrid.controlplane.scheduler.policy;

import java.util.List;
import java.util.Optional;

public interface GlobalClusterSelectionPolicy {
    Optional<ClusterChoice> chooseCluster(JobCandidate job, List<ClusterCandidate> candidateClusters);
}
