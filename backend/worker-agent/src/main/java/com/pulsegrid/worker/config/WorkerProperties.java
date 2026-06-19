package com.pulsegrid.worker.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

@ConfigurationProperties(prefix = "pulsegrid.worker")
public record WorkerProperties(
        String id,
        String region,
        int cpu,
        int memoryMb,
        Integer vramMb,
        String commandQueue,
        String artifactRoot,
        Map<String, String> tags
) {
}

