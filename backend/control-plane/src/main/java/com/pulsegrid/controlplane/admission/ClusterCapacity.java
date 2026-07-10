package com.pulsegrid.controlplane.admission;

import com.pulsegrid.common.resources.ResourceProfile;

public record ClusterCapacity(
        String region,
        String status,
        ResourceProfile totalResources
) {
}
