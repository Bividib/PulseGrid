package com.pulsegrid.controlplane.cluster.regional;

import java.util.List;
import java.util.Optional;

import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.placement.LocalPlacementPolicy;
import com.pulsegrid.controlplane.cluster.placement.WorkerChoice;
import com.pulsegrid.controlplane.cluster.placement.WorkerPlacementRequest;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import com.pulsegrid.controlplane.cluster.resource.ResourceManager;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

@Service
public class RegionalPlacementServiceImpl implements RegionalPlacementService {
    private static final Logger log = LoggerFactory.getLogger(RegionalPlacementServiceImpl.class);

    private final WorkerRegistry workerRegistry;
    private final ResourceManager resourceManager;
    private final LocalPlacementPolicy localPlacementPolicy;
    private final RegionalPlacementRepository regionalPlacementRepository;
    private final AttemptLifecycleRepository attemptLifecycleRepository;
    private final Clock clock;
    private final PulseGridTransitionMetrics metrics;

    public RegionalPlacementServiceImpl(
            WorkerRegistry workerRegistry,
            ResourceManager resourceManager,
            LocalPlacementPolicy localPlacementPolicy,
            RegionalPlacementRepository regionalPlacementRepository,
            AttemptLifecycleRepository attemptLifecycleRepository,
            Clock clock,
            PulseGridTransitionMetrics metrics
    ) {
        this.workerRegistry = workerRegistry;
        this.resourceManager = resourceManager;
        this.localPlacementPolicy = localPlacementPolicy;
        this.regionalPlacementRepository = regionalPlacementRepository;
        this.attemptLifecycleRepository = attemptLifecycleRepository;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Override
    public RegionalPlacementResult placeWorker(PlaceAttemptCommand command) {
        WorkerPlacementRequest request = WorkerPlacementRequest.from(command);
        List<WorkerSnapshot> eligibleWorkers = workerRegistry.liveSnapshotsForCluster(request.clusterId()).stream()
                .filter(worker -> request.region().equals(worker.region()))
                .filter(worker -> resourceManager.canFit(request.resources(), worker.availableResources()))
                .toList();

        List<WorkerSnapshot> remainingWorkers = eligibleWorkers;
        RegionalPlacementResult lastWorkerRejection = null;
        while (!remainingWorkers.isEmpty()) {
            List<WorkerSnapshot> candidates = remainingWorkers;
            Optional<WorkerSnapshot> chosenWorker = localPlacementPolicy.chooseWorker(request, candidates)
                    .flatMap(choice -> findChosenWorker(candidates, choice));
            if (chosenWorker.isEmpty()) {
                break;
            }

            RegionalPlacementResult result = regionalPlacementRepository.assign(request, chosenWorker.get());
            metrics.placementCompleted(result.status());
            if (result.assigned()) {
                return result;
            }
            if (!canRetryDifferentWorker(result.status())) {
                log.info("Regional placement did not assign attempt: {}", result);
                if (shouldRecordPlacementRejected(result.status())) {
                    recordPlacementRejected(request, result, clock.instant());
                }
                return result;
            }

            log.info("Regional placement rejected worker {} for attempt {} with status {}; trying another worker if available.",
                    chosenWorker.get().workerName(),
                    request.attemptId(),
                    result.status());
            lastWorkerRejection = result;
            remainingWorkers = withoutWorker(remainingWorkers, chosenWorker.get());
        }

        RegionalPlacementResult result = lastWorkerRejection == null
                ? noEligibleWorker(request)
                : lastWorkerRejection;
        if (lastWorkerRejection == null) {
            metrics.placementCompleted(result.status());
        }
        log.info("Regional placement skipped: {}", result);
        recordPlacementRejected(request, result, clock.instant());
        return result;
    }

    private RegionalPlacementResult noEligibleWorker(WorkerPlacementRequest request) {
        return RegionalPlacementResult.skipped(
                RegionalPlacementStatus.NO_ELIGIBLE_WORKER,
                request.jobId(),
                request.attemptId(),
                null,
                "No live worker in region " + request.region() + " could fit the placement request."
        );
    }

    private void recordPlacementRejected(WorkerPlacementRequest request, RegionalPlacementResult result, Instant now) {
        AttemptLifecycleResult lifecycleResult = attemptLifecycleRepository.recordPlacementRejected(
                request.attemptId(),
                now,
                result.message()
        );
        log.info("Recorded placement rejection for attempt {} with lifecycle result {}.", request.attemptId(), lifecycleResult);
    }

    private boolean canRetryDifferentWorker(RegionalPlacementStatus status) {
        return status == RegionalPlacementStatus.INSUFFICIENT_CAPACITY;
    }

    private boolean shouldRecordPlacementRejected(RegionalPlacementStatus status) {
        return status == RegionalPlacementStatus.NO_ELIGIBLE_WORKER
                || status == RegionalPlacementStatus.WORKER_NOT_AVAILABLE
                || status == RegionalPlacementStatus.INSUFFICIENT_CAPACITY;
    }

    private Optional<WorkerSnapshot> findChosenWorker(List<WorkerSnapshot> workers, WorkerChoice choice) {
        return workers.stream()
                .filter(worker -> worker.workerId().equals(choice.workerId()))
                .findFirst();
    }

    private List<WorkerSnapshot> withoutWorker(List<WorkerSnapshot> workers, WorkerSnapshot rejectedWorker) {
        return workers.stream()
                .filter(worker -> !worker.workerId().equals(rejectedWorker.workerId()))
                .toList();
    }
}
