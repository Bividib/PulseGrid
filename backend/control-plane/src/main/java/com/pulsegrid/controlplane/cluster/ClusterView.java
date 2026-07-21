package com.pulsegrid.controlplane.cluster;

import com.pulsegrid.common.domain.ClusterStatus;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ClusterView(UUID clusterId, String name, String region, ClusterStatus status,
        Integer totalCpu, Integer totalMemoryMb, Integer totalVramMb,
        Integer availableCpu, Integer availableMemoryMb, Integer availableVramMb,
        Integer workerTotalCpu, Integer workerTotalMemoryMb, Integer workerTotalVramMb,
        int queueDepth, int healthyWorkerCount, int runningAttemptCount, int workerCount,
        Instant lastCapacityReportAt, boolean capacityStale, Map<String,String> tags) {}
