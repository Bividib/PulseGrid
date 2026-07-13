package com.pulsegrid.controlplane.cluster.placement;

import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.common.resources.ResourceProfile;

import java.util.Map;
import java.util.UUID;

public record WorkerPlacementRequest(
        UUID jobId,
        UUID attemptId,
        int attemptNumber,
        UUID clusterId,
        String region,
        String image,
        String command,
        Map<String, String> environment,
        ResourceProfile resources,
        int timeoutSeconds,
        Map<String, String> tags
) {
    public WorkerPlacementRequest {
        if (jobId == null) {
            throw new IllegalArgumentException("jobId must not be null.");
        }
        if (attemptId == null) {
            throw new IllegalArgumentException("attemptId must not be null.");
        }
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be positive.");
        }
        if (clusterId == null) {
            throw new IllegalArgumentException("clusterId must not be null.");
        }
        if (region == null || region.isBlank()) {
            throw new IllegalArgumentException("region must not be blank.");
        }
        if (image == null || image.isBlank()) {
            throw new IllegalArgumentException("image must not be blank.");
        }
        if (command == null || command.isBlank()) {
            throw new IllegalArgumentException("command must not be blank.");
        }
        if (resources == null) {
            throw new IllegalArgumentException("resources must not be null.");
        }
        if (timeoutSeconds < 1) {
            throw new IllegalArgumentException("timeoutSeconds must be positive.");
        }
        environment = Map.copyOf(environment == null ? Map.of() : environment);
        tags = Map.copyOf(tags == null ? Map.of() : tags);
    }

    public static WorkerPlacementRequest from(PlaceAttemptCommand command) {
        return new WorkerPlacementRequest(
                command.jobId(),
                command.attemptId(),
                command.attemptNumber(),
                command.clusterId(),
                command.region(),
                command.image(),
                command.command(),
                command.environment(),
                ResourceProfile.of(command.requestedCpu(), command.requestedMemoryMb(), command.requestedVramMb()),
                command.timeoutSeconds(),
                command.tags()
        );
    }
}
