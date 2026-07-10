package com.pulsegrid.controlplane.scheduler.policy;

import com.pulsegrid.common.domain.ClusterStatus;
import com.pulsegrid.common.resources.ResourceProfile;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ClusterCandidate(
        UUID clusterId,
        String name,
        String region,
        ClusterStatus status,
        boolean capacityFresh,
        ResourceProfile availableResources,
        ResourceProfile workerAvailableResources,
        int queueDepth,
        Map<String, String> tags,
        Instant lastCapacityReportAt
) {
    public ClusterCandidate {
        if (availableResources == null) {
            throw new IllegalArgumentException("availableResources must not be null.");
        }
        if (workerAvailableResources == null) {
            throw new IllegalArgumentException("workerAvailableResources must not be null.");
        }
        tags = Map.copyOf(tags == null ? Map.of() : tags);
    }
}
