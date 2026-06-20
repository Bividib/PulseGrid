package com.pulsegrid.controlplane.cluster.registry;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("pulsegrid.worker-registry")
public class WorkerRegistryProperties {
    private Duration staleAfter = Duration.ofSeconds(10);

    public Duration getStaleAfter() {
        return staleAfter;
    }

    public void setStaleAfter(Duration staleAfter) {
        if (staleAfter == null || staleAfter.isZero() || staleAfter.isNegative()) {
            throw new IllegalArgumentException("staleAfter must be positive.");
        }
        this.staleAfter = staleAfter;
    }
}
