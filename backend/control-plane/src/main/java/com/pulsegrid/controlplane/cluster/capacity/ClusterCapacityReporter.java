package com.pulsegrid.controlplane.cluster.capacity;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Service
public class ClusterCapacityReporter {
    private final WorkerRegistry workerRegistry;
    private final ClusterCapacitySnapshotRepository repository;
    private final Clock clock;

    public ClusterCapacityReporter(
            WorkerRegistry workerRegistry,
            ClusterCapacitySnapshotRepository repository,
            Clock clock
    ) {
        this.workerRegistry = workerRegistry;
        this.repository = repository;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.scheduler.capacity-refresh-ms:2000}")
    public void refreshAll() {
        repository.findClusterIds().forEach(this::refreshCluster);
    }

    public void refreshCluster(UUID clusterId) {
        List<WorkerSnapshot> healthyWorkers = workerRegistry.liveSnapshotsForCluster(clusterId).stream()
                .filter(worker -> worker.status() == WorkerStatus.HEALTHY)
                .toList();
        ClusterCapacityLoad load = repository.load(clusterId);
        repository.persist(snapshot(clusterId, healthyWorkers, load), clock.instant());
    }

    private ClusterCapacitySnapshot snapshot(
            UUID clusterId,
            List<WorkerSnapshot> healthyWorkers,
            ClusterCapacityLoad load
    ) {
        String region = healthyWorkers.stream()
                .map(WorkerSnapshot::region)
                .findFirst()
                .orElse("");
        int totalCpu = healthyWorkers.stream().mapToInt(WorkerSnapshot::totalCpu).sum();
        int totalMemoryMb = healthyWorkers.stream().mapToInt(WorkerSnapshot::totalMemoryMb).sum();
        Integer totalVramMb = nullableSumVram(healthyWorkers);
        int reportedAvailableCpu = healthyWorkers.stream().mapToInt(WorkerSnapshot::availableCpu).sum();
        int reportedAvailableMemoryMb = healthyWorkers.stream().mapToInt(WorkerSnapshot::availableMemoryMb).sum();
        Integer reportedAvailableVramMb = nullableAvailableVram(healthyWorkers);

        int durableCpu = Math.max(0, totalCpu - load.reservedCpu());
        int durableMemoryMb = Math.max(0, totalMemoryMb - load.reservedMemoryMb());
        Integer durableVramMb = totalVramMb == null ? null : Math.max(0, totalVramMb - load.reservedVramMb());

        return new ClusterCapacitySnapshot(
                clusterId,
                region,
                Math.min(reportedAvailableCpu, durableCpu),
                Math.min(reportedAvailableMemoryMb, durableMemoryMb),
                minNullable(reportedAvailableVramMb, durableVramMb),
                healthyWorkers.size(),
                load.runningAttempts(),
                load.queueDepth()
        );
    }

    private Integer nullableSumVram(List<WorkerSnapshot> workers) {
        if (workers.stream().anyMatch(worker -> worker.totalVramMb() == null)) {
            return null;
        }
        return workers.stream().mapToInt(WorkerSnapshot::totalVramMb).sum();
    }

    private Integer nullableAvailableVram(List<WorkerSnapshot> workers) {
        if (workers.stream().anyMatch(worker -> worker.availableVramMb() == null)) {
            return null;
        }
        return workers.stream().mapToInt(WorkerSnapshot::availableVramMb).sum();
    }

    private Integer minNullable(Integer left, Integer right) {
        if (left == null || right == null) {
            return null;
        }
        return Math.min(left, right);
    }
}
