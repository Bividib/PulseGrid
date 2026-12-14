package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record WorkerHeartbeatEvent(
        UUID workerId,
        UUID workerSessionId,
        String workerName,
        String region,
        long heartbeatSequence,
        String status,
        int totalCpu,
        int totalMemoryMb,
        Integer totalVramMb,
        int availableCpu,
        int availableMemoryMb,
        Integer availableVramMb,
        String runningAttemptId,
        Map<String, String> tags,
        Instant observedAt,
        List<WorkerActiveAttempt> activeAttempts,
        double physicalCpuPercent,
        long physicalMemoryUsedMb,
        Instant sessionStartedAt,
        WorkerSystemInformation systemInformation
) {
    public WorkerHeartbeatEvent(
            UUID workerId, UUID workerSessionId, String workerName, String region,
            long heartbeatSequence, String status, int totalCpu, int totalMemoryMb,
            Integer totalVramMb, int availableCpu, int availableMemoryMb, Integer availableVramMb,
            String runningAttemptId, Map<String, String> tags, Instant observedAt) {
        this(workerId, workerSessionId, workerName, region, heartbeatSequence, status,
                totalCpu, totalMemoryMb, totalVramMb, availableCpu, availableMemoryMb, availableVramMb,
                runningAttemptId, tags, observedAt, List.of(), 0, 0, observedAt, null);
    }

    public WorkerHeartbeatEvent {
        activeAttempts = List.copyOf(activeAttempts == null ? List.of() : activeAttempts);
        tags = Map.copyOf(tags == null ? Map.of() : tags);
    }
}

