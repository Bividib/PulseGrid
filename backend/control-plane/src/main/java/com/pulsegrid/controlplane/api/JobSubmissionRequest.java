package com.pulsegrid.controlplane.api;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.common.scheduling.RegionConstraint;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record JobSubmissionRequest(
        UUID userId,
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 500) String image,
        @NotBlank @Size(max = 4000) String command,
        Map<String, String> environment,
        @Size(max = 100) String preferredRegion,
        @NotNull RegionMode regionMode,
        @Min(1) int requestedCpu,
        @Min(1) int requestedMemoryMb,
        @PositiveOrZero Integer requestedVramMb,
        @Min(0) @Max(10) int priority,
        @Min(1) int timeoutSeconds,
        @Min(0) int maxRetries,
        @Positive Integer estimatedRuntimeSeconds,
        Instant scheduledFor,
        Map<String, String> tags
) {
    public ResourceProfile resources() {
        return ResourceProfile.of(requestedCpu, requestedMemoryMb, requestedVramMb);
    }

    public RegionConstraint regionConstraint() {
        return new RegionConstraint(regionMode, preferredRegion);
    }
}
