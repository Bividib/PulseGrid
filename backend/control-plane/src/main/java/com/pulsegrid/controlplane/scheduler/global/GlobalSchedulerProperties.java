package com.pulsegrid.controlplane.scheduler.global;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pulsegrid.scheduler")
public class GlobalSchedulerProperties {
    private long clusterCapacityTtlSeconds = 30;

    public long getClusterCapacityTtlSeconds() {
        return clusterCapacityTtlSeconds;
    }

    public void setClusterCapacityTtlSeconds(long clusterCapacityTtlSeconds) {
        if (clusterCapacityTtlSeconds <= 0) {
            throw new IllegalArgumentException("clusterCapacityTtlSeconds must be positive.");
        }
        this.clusterCapacityTtlSeconds = clusterCapacityTtlSeconds;
    }
}
