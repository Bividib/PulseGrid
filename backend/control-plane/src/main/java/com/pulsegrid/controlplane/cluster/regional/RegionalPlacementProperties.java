package com.pulsegrid.controlplane.cluster.regional;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("pulsegrid.regional-placement")
public class RegionalPlacementProperties {
    private Duration assignmentLeaseDuration = Duration.ofMinutes(5);

    public Duration getAssignmentLeaseDuration() {
        return assignmentLeaseDuration;
    }

    public void setAssignmentLeaseDuration(Duration assignmentLeaseDuration) {
        if (assignmentLeaseDuration == null || assignmentLeaseDuration.isZero() || assignmentLeaseDuration.isNegative()) {
            throw new IllegalArgumentException("assignmentLeaseDuration must be positive.");
        }
        this.assignmentLeaseDuration = assignmentLeaseDuration;
    }
}
