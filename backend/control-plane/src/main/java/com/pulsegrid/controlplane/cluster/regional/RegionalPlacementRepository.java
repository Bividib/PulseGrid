package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.controlplane.cluster.placement.WorkerPlacementRequest;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;

public interface RegionalPlacementRepository {
    RegionalPlacementResult assign(WorkerPlacementRequest request, WorkerSnapshot worker);
}
