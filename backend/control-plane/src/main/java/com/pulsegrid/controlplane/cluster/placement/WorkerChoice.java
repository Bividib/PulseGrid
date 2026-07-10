package com.pulsegrid.controlplane.cluster.placement;

import java.util.UUID;

public record WorkerChoice(
        UUID workerId,
        String workerName
) {
}
