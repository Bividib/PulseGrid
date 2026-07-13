package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.events.AttemptCancelledEvent;
import com.pulsegrid.common.events.AttemptCompletedEvent;
import com.pulsegrid.common.events.AttemptFailedEvent;
import com.pulsegrid.common.events.AttemptStartedEvent;
import com.pulsegrid.common.messaging.commands.CancelClusterAttemptCommand;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.capacity.ClusterCapacityReporter;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistryUpdate;
import com.pulsegrid.controlplane.cluster.registry.WorkerStatusWriter;
import org.springframework.stereotype.Service;

@Service
public class RegionalClusterManager {
    private final WorkerRegistry workerRegistry;
    private final WorkerStatusWriter workerStatusWriter;
    private final ClusterCapacityReporter clusterCapacityReporter;
    private final RegionalPlacementService regionalPlacementService;
    private final AttemptLifecycleRepository attemptLifecycleRepository;
    private final RegionalCancellationRepository regionalCancellationRepository;

    public RegionalClusterManager(
            WorkerRegistry workerRegistry,
            WorkerStatusWriter workerStatusWriter,
            ClusterCapacityReporter clusterCapacityReporter,
            RegionalPlacementService regionalPlacementService,
            AttemptLifecycleRepository attemptLifecycleRepository,
            RegionalCancellationRepository regionalCancellationRepository
    ) {
        this.workerRegistry = workerRegistry;
        this.workerStatusWriter = workerStatusWriter;
        this.clusterCapacityReporter = clusterCapacityReporter;
        this.regionalPlacementService = regionalPlacementService;
        this.attemptLifecycleRepository = attemptLifecycleRepository;
        this.regionalCancellationRepository = regionalCancellationRepository;
    }

    public void handleHeartbeat(WorkerHeartbeatEvent heartbeat) {
        WorkerRegistryUpdate update = workerRegistry.recordHeartbeat(heartbeat);
        if (update.accepted()) {
            workerStatusWriter.persistHeartbeat(update.snapshot(), update.statusChanged());
            clusterCapacityReporter.refreshCluster(update.snapshot().clusterId());
        }
    }

    public RegionalPlacementResult handlePlaceAttempt(PlaceAttemptCommand placeAttemptCommand) {
        return this.regionalPlacementService.placeWorker(placeAttemptCommand);
    }

    public RegionalCancellationResult handleCancelAttempt(CancelClusterAttemptCommand command) {
        return regionalCancellationRepository.dispatch(command);
    }

    public AttemptLifecycleResult handleAttemptStarted(AttemptStartedEvent event) {
        return attemptLifecycleRepository.recordStarted(event);
    }

    public AttemptLifecycleResult handleAttemptCompleted(AttemptCompletedEvent event) {
        return attemptLifecycleRepository.recordCompleted(event);
    }

    public AttemptLifecycleResult handleAttemptFailed(AttemptFailedEvent event) {
        return attemptLifecycleRepository.recordFailed(event);
    }

    public AttemptLifecycleResult handleAttemptCancelled(AttemptCancelledEvent event) {
        return attemptLifecycleRepository.recordCancelled(event);
    }
}
