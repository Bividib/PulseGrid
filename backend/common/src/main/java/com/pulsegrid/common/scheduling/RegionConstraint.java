package com.pulsegrid.common.scheduling;

import com.pulsegrid.common.domain.RegionMode;

import java.util.Objects;

public record RegionConstraint(
        RegionMode mode,
        String preferredRegion
) {
    public RegionConstraint {
        Objects.requireNonNull(mode, "mode must not be null");
    }

    public boolean missingRequiredRegion() {
        return mode == RegionMode.REQUIRE && !hasPreferredRegion();
    }

    public boolean hasPreferredRegion() {
        return preferredRegion != null && !preferredRegion.isBlank();
    }

    public boolean allows(String region) {
        return mode != RegionMode.REQUIRE || (hasPreferredRegion() && preferredRegion.equals(region));
    }

    public boolean prefers(String region) {
        return mode == RegionMode.PREFER && hasPreferredRegion() && preferredRegion.equals(region);
    }
}
