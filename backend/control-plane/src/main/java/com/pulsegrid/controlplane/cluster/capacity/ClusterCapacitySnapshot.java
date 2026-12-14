package com.pulsegrid.controlplane.cluster.capacity;

import java.util.UUID;

public record ClusterCapacitySnapshot(
        UUID clusterId,
        String region,
        int workerTotalCpu,
        int workerTotalMemoryMb,
        Integer workerTotalVramMb,
        int availableCpu,
        int availableMemoryMb,
        Integer availableVramMb,
        int healthyWorkers,
        int runningAttempts,
        int queueDepth
) {
}
