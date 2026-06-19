package com.pulsegrid.controlplane.admission;

public record ClusterCapacity(
        String region,
        String status,
        Integer totalCpu,
        Integer totalMemoryMb,
        Integer totalVramMb
) {
}
