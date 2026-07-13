package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.resources.ResourceProfile;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record WorkerSnapshot(
        UUID workerId,
        UUID workerSessionId,
        UUID clusterId,
        String workerName,
        String region,
        long heartbeatSequence,
        WorkerStatus status,
        int totalCpu,
        int totalMemoryMb,
        Integer totalVramMb,
        int availableCpu,
        int availableMemoryMb,
        Integer availableVramMb,
        String runningAttemptId,
        Map<String, String> tags,
        Instant observedAt,
        Instant receivedAt
) {
    public static WorkerSnapshot configured(ConfiguredWorker worker) {
        return new WorkerSnapshot(
                worker.workerId(),
                null,
                worker.clusterId(),
                worker.workerName(),
                worker.region(),
                0,
                worker.status(),
                worker.totalCpu(),
                worker.totalMemoryMb(),
                worker.totalVramMb(),
                worker.totalCpu(),
                worker.totalMemoryMb(),
                worker.totalVramMb(),
                null,
                copyTags(worker.tags()),
                null,
                null
        );
    }

    public static WorkerSnapshot withStatus(WorkerSnapshot snapshot, WorkerStatus status) {
        return new WorkerSnapshot(
                snapshot.workerId(),
                snapshot.workerSessionId(),
                snapshot.clusterId(),
                snapshot.workerName(),
                snapshot.region(),
                snapshot.heartbeatSequence(),
                status,
                snapshot.totalCpu(),
                snapshot.totalMemoryMb(),
                snapshot.totalVramMb(),
                snapshot.availableCpu(),
                snapshot.availableMemoryMb(),
                snapshot.availableVramMb(),
                snapshot.runningAttemptId(),
                copyTags(snapshot.tags()),
                snapshot.observedAt(),
                snapshot.receivedAt()
        );
    }

    private static Map<String, String> copyTags(Map<String, String> tags) {
        return Map.copyOf(tags == null ? Map.of() : tags);
    }

    public ResourceProfile totalResources() {
        return ResourceProfile.of(totalCpu, totalMemoryMb, totalVramMb);
    }

    public ResourceProfile availableResources() {
        return ResourceProfile.of(availableCpu, availableMemoryMb, availableVramMb);
    }

    public int runningAttempts() {
        return runningAttemptId == null ? 0 : 1;
    }
}
