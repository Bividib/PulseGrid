package com.pulsegrid.controlplane.cluster.placement;

import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;

import java.util.List;
import java.util.Optional;

public interface LocalPlacementPolicy {
    Optional<WorkerChoice> chooseWorker(WorkerPlacementRequest request, List<WorkerSnapshot> candidateWorkers);
}
