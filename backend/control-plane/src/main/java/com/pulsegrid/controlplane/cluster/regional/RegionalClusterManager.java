package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistryUpdate;
import com.pulsegrid.controlplane.cluster.registry.WorkerStatusWriter;
import org.springframework.stereotype.Service;

@Service
public class RegionalClusterManager {
    private final WorkerRegistry workerRegistry;
    private final WorkerStatusWriter workerStatusWriter;
    private final RegionalPlacementService regionalPlacementService;

    public RegionalClusterManager(WorkerRegistry workerRegistry, WorkerStatusWriter workerStatusWriter, RegionalPlacementService regionalPlacementService) {
        this.workerRegistry = workerRegistry;
        this.workerStatusWriter = workerStatusWriter;
        this.regionalPlacementService = regionalPlacementService;
    }

    public void handleHeartbeat(WorkerHeartbeatEvent heartbeat) {
        WorkerRegistryUpdate update = workerRegistry.recordHeartbeat(heartbeat);
        if (update.accepted() && update.statusChanged()) {
            workerStatusWriter.persistTransition(update.snapshot());
        }
    }

    public RegionalPlacementResult handlePlaceAttempt(PlaceAttemptCommand placeAttemptCommand) {
        return this.regionalPlacementService.placeWorker(placeAttemptCommand);
    }
}
