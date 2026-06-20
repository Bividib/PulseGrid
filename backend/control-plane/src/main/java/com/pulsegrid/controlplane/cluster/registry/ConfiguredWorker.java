package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;

import java.util.Map;
import java.util.UUID;

public record ConfiguredWorker(
        UUID workerId,
        UUID clusterId,
        String workerName,
        String region,
        WorkerStatus status,
        int totalCpu,
        int totalMemoryMb,
        Integer totalVramMb,
        Map<String, String> tags
) {
}
