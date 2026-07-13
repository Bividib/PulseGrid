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
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;

@Service
public class RegionalClusterManager {
    private final WorkerRegistry workerRegistry;
    private final WorkerStatusWriter workerStatusWriter;
    private final ClusterCapacityReporter clusterCapacityReporter;
    private final RegionalPlacementService regionalPlacementService;
    private final AttemptLifecycleRepository attemptLifecycleRepository;
    private final RegionalCancellationRepository regionalCancellationRepository;
    private final PulseGridTransitionMetrics metrics;

    public RegionalClusterManager(
            WorkerRegistry workerRegistry,
            WorkerStatusWriter workerStatusWriter,
            ClusterCapacityReporter clusterCapacityReporter,
            RegionalPlacementService regionalPlacementService,
            AttemptLifecycleRepository attemptLifecycleRepository,
            RegionalCancellationRepository regionalCancellationRepository,
            PulseGridTransitionMetrics metrics
    ) {
        this.workerRegistry = workerRegistry;
        this.workerStatusWriter = workerStatusWriter;
        this.clusterCapacityReporter = clusterCapacityReporter;
        this.regionalPlacementService = regionalPlacementService;
        this.attemptLifecycleRepository = attemptLifecycleRepository;
        this.regionalCancellationRepository = regionalCancellationRepository;
        this.metrics = metrics;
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
        AttemptLifecycleResult result = attemptLifecycleRepository.recordStarted(event);
        metrics.attemptStarted(result);
        return result;
    }

    public AttemptLifecycleResult handleAttemptCompleted(AttemptCompletedEvent event) {
        AttemptLifecycleResult result = attemptLifecycleRepository.recordCompleted(event);
        metrics.attemptCompleted(result);
        return result;
    }

    public AttemptLifecycleResult handleAttemptFailed(AttemptFailedEvent event) {
        AttemptLifecycleResult result = attemptLifecycleRepository.recordFailed(event);
        metrics.attemptFailed(result);
        return result;
    }

    public AttemptLifecycleResult handleAttemptCancelled(AttemptCancelledEvent event) {
        AttemptLifecycleResult result = attemptLifecycleRepository.recordCancelled(event);
        metrics.attemptCancelled(result);
        return result;
    }
}
