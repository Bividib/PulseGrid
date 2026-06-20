package com.pulsegrid.common.messaging.commands;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record RunAttemptCommand(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        UUID workerId,
        String workerName,
        String region,
        int assignmentGeneration,
        String fencingToken,
        String image,
        String command,
        Map<String, String> environment,
        int requestedCpu,
        int requestedMemoryMb,
        Integer requestedVramMb,
        int timeoutSeconds
) {
    public RunAttemptCommand {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(workerId, "workerId");
        workerName = requireText(workerName, "workerName");
        region = requireText(region, "region");
        fencingToken = requireText(fencingToken, "fencingToken");
        image = requireText(image, "image");
        command = requireText(command, "command");
        environment = Map.copyOf(environment == null ? Map.of() : environment);

        if (attemptNumber < 1 || assignmentGeneration < 1) {
            throw new IllegalArgumentException("Attempt number and assignment generation must be positive.");
        }
        if (requestedCpu < 1 || requestedMemoryMb < 1 || timeoutSeconds < 1) {
            throw new IllegalArgumentException("CPU, memory, and timeout requests must be positive.");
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
