package com.pulsegrid.controlplane.cluster.placement;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
public final class LeastLoadedWorkerPolicy implements LocalPlacementPolicy {
    @Override
    public Optional<WorkerChoice> chooseWorker(WorkerPlacementRequest request, List<WorkerSnapshot> candidateWorkers) {
        return candidateWorkers.stream()
                .filter(worker -> worker.status() == WorkerStatus.HEALTHY)
                .filter(worker -> worker.availableResources().fits(request.resources()))
                .min(leastLoadedOrder(request))
                .map(worker -> new WorkerChoice(worker.workerId(), worker.workerName()));
    }

    private Comparator<WorkerSnapshot> leastLoadedOrder(WorkerPlacementRequest request) {
        return Comparator
                .comparingInt(WorkerSnapshot::runningAttempts)
                .thenComparing(
                        worker -> worker.availableResources().remainingCpuAfter(request.resources()),
                        Comparator.reverseOrder()
                )
                .thenComparing(
                        worker -> worker.availableResources().remainingMemoryMbAfter(request.resources()),
                        Comparator.reverseOrder()
                )
                .thenComparing(WorkerSnapshot::workerName)
                .thenComparing(WorkerSnapshot::workerId);
    }
}
