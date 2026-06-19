package com.pulsegrid.controlplane.admission;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pulsegrid.admission")
public record AdmissionProperties(
        int maxTimeoutSeconds,
        int maxRetries
) {
    public AdmissionProperties {
        if (maxTimeoutSeconds <= 0) {
            throw new IllegalArgumentException("maxTimeoutSeconds must be greater than zero");
        }
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries must not be negative");
        }
    }
}
