package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.events.WorkerActiveAttempt;
import com.pulsegrid.common.events.WorkerSystemInformation;

import java.time.Instant;
import java.util.List;

public record WorkerRuntimeTelemetry(
        List<WorkerActiveAttempt> activeAttempts,
        double physicalCpuPercent,
        long physicalMemoryUsedMb,
        Instant sessionStartedAt,
        WorkerSystemInformation systemInformation
) {
    public WorkerRuntimeTelemetry {
        activeAttempts = List.copyOf(activeAttempts == null ? List.of() : activeAttempts);
    }

    public static WorkerRuntimeTelemetry empty() {
        return new WorkerRuntimeTelemetry(List.of(), 0, 0, null, null);
    }
}
