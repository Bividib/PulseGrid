package com.pulsegrid.common.messaging.commands;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record PlaceAttemptCommand(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        UUID clusterId,
        String region,
        String image,
        String command,
        Map<String, String> environment,
        int requestedCpu,
        int requestedMemoryMb,
        Integer requestedVramMb,
        int timeoutSeconds,
        Map<String, String> tags
) {
    public PlaceAttemptCommand {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(clusterId, "clusterId");
        region = requireText(region, "region");
        image = requireText(image, "image");
        command = requireText(command, "command");
        environment = Map.copyOf(environment == null ? Map.of() : environment);
        tags = Map.copyOf(tags == null ? Map.of() : tags);

        if (attemptNumber < 1 || requestedCpu < 1 || requestedMemoryMb < 1 || timeoutSeconds < 1) {
            throw new IllegalArgumentException("Attempt number, CPU, memory, and timeout must be positive.");
        }
        if (requestedVramMb != null && requestedVramMb < 0) {
            throw new IllegalArgumentException("requestedVramMb must not be negative.");
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank.");
        }
        return value;
    }
}
