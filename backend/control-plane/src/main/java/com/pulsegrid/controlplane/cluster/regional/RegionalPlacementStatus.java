package com.pulsegrid.controlplane.cluster.regional;

public enum RegionalPlacementStatus {
    ASSIGNED,
    ALREADY_ASSIGNED,
    NO_ELIGIBLE_WORKER,
    STALE_COMMAND,
    WORKER_NOT_AVAILABLE,
    INSUFFICIENT_CAPACITY
}
