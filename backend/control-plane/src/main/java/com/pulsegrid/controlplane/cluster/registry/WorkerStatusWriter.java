package com.pulsegrid.controlplane.cluster.registry;

public interface WorkerStatusWriter {
    void persistTransition(WorkerSnapshot snapshot);
}
