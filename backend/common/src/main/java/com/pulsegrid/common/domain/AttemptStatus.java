package com.pulsegrid.common.domain;

public enum AttemptStatus {
    CREATED,
    ROUTED_TO_CLUSTER,
    ASSIGNED,
    STARTING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    TIMED_OUT,
    CANCELLED,
    LOST
}

