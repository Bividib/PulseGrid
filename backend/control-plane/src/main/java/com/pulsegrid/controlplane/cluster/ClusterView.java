package com.pulsegrid.controlplane.cluster;

import com.pulsegrid.common.domain.ClusterStatus;

import java.time.Instant;
import java.util.UUID;

public record ClusterView(
        UUID clusterId,
        String name,
        String region,
        ClusterStatus status,
        Integer totalCpu,
        Integer totalMemoryMb,
        Integer totalVramMb,
        Instant lastCapacityReportAt
) {
}
