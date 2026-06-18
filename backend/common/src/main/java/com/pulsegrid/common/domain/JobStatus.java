package com.pulsegrid.common.domain;

public enum JobStatus {
    CREATED,
    QUEUED,
    ROUTED,
    SCHEDULED,
    STARTING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    RETRYING,
    CANCEL_REQUESTED,
    CANCELLED,
    TIMED_OUT,
    DEAD_LETTER
}

