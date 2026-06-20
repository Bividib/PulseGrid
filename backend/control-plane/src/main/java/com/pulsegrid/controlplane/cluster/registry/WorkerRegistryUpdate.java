package com.pulsegrid.controlplane.cluster.registry;

public record WorkerRegistryUpdate(
        boolean accepted,
        boolean statusChanged,
        WorkerSnapshot snapshot
) {
    public static WorkerRegistryUpdate ignored(WorkerSnapshot snapshot) {
        return new WorkerRegistryUpdate(false, false, snapshot);
    }
}
