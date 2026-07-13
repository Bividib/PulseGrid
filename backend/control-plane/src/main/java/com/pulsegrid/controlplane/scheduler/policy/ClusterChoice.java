package com.pulsegrid.controlplane.scheduler.policy;

import java.util.UUID;

public record ClusterChoice(
        UUID clusterId,
        String region
) {
}
