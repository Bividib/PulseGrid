package com.pulsegrid.controlplane.cluster.capacity;

public record ClusterCapacityLoad(
        int reservedCpu,
        int reservedMemoryMb,
        int reservedVramMb,
        int runningAttempts,
        int queueDepth
) {
}
