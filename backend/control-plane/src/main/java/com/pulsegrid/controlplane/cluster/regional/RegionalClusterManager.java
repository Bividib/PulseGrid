package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import org.springframework.stereotype.Service;

@Service
public class RegionalClusterManager {
    private final WorkerRegistry workerRegistry;

    public RegionalClusterManager(WorkerRegistry workerRegistry) {
        this.workerRegistry = workerRegistry;
    }

    public void handleHeartbeat(WorkerHeartbeatEvent heartbeat) {
        workerRegistry.recordHeartbeat(heartbeat);
    }
}

