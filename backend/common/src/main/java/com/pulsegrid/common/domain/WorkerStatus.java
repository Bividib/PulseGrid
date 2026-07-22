package com.pulsegrid.common.domain;

public enum WorkerStatus {
    STARTING,
    READY,
    DRAINING,
    DRAINED,
    RESTART_QUEUED,
    RESTARTING,
    KILLING,
    KILLED,
    OFFLINE,
    UNKNOWN,
    UNHEALTHY,
    // Accepted only for compatibility with heartbeat payloads from an older agent.
    REGISTERED,
    HEALTHY,
    SUSPECT;

    public boolean isSchedulable() {
        return this == READY || this == HEALTHY;
    }

    public boolean isTransitional() {
        return this == STARTING || this == DRAINING || this == RESTART_QUEUED
                || this == RESTARTING || this == KILLING;
    }

    public boolean isStopped() {
        return this == KILLED || this == OFFLINE;
    }
}

