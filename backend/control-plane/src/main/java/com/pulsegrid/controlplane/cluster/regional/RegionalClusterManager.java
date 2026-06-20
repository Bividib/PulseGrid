package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistryUpdate;
import com.pulsegrid.controlplane.cluster.registry.WorkerStatusStore;
import org.springframework.stereotype.Service;

@Service
public class RegionalClusterManager {
    private final WorkerRegistry workerRegistry;
    private final WorkerStatusStore workerStatusStore;

    public RegionalClusterManager(WorkerRegistry workerRegistry, WorkerStatusStore workerStatusStore) {
        this.workerRegistry = workerRegistry;
        this.workerStatusStore = workerStatusStore;
    }

    public void handleHeartbeat(WorkerHeartbeatEvent heartbeat) {
        WorkerRegistryUpdate update = workerRegistry.recordHeartbeat(heartbeat);
        if (update.accepted() && update.statusChanged()) {
            workerStatusStore.persistTransition(update.snapshot());
        }
    }
}

