package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;

import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import com.pulsegrid.common.events.WorkerActiveAttempt;
import com.pulsegrid.common.events.WorkerSystemInformation;

public record WorkerView(
        UUID workerId,
        UUID workerSessionId,
        UUID clusterId,
        String workerName,
        String region,
        long heartbeatSequence,
        WorkerStatus status,
        boolean stale,
        int totalCpu,
        int totalMemoryMb,
        Integer totalVramMb,
        int availableCpu,
        int availableMemoryMb,
        Integer availableVramMb,
        boolean busy,
        Map<String, String> tags,
        Instant observedAt,
        Instant receivedAt,
        List<WorkerActiveAttempt> activeAttempts,
        double physicalCpuPercent,
        long physicalMemoryUsedMb,
        Instant sessionStartedAt,
        WorkerSystemInformation systemInformation
) {
}
