package com.pulsegrid.controlplane.jobs;

public enum JobCancellationStatus {
    CANCELLED,
    REQUESTED,
    DUPLICATE,
    CONFLICT,
    NOT_FOUND
}
