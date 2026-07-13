package com.pulsegrid.controlplane.cluster.registry;

public interface WorkerStatusWriter {
    void persistHeartbeat(WorkerSnapshot snapshot, boolean statusChanged);
}
