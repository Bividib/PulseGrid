package com.pulsegrid.common.scheduling;

import com.pulsegrid.common.domain.RegionMode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RegionConstraintTest {
    @Test
    void requireAllowsOnlyTheRequestedRegion() {
        RegionConstraint constraint = new RegionConstraint(RegionMode.REQUIRE, "eu-west-1");

        assertThat(constraint.allows("eu-west-1")).isTrue();
        assertThat(constraint.allows("us-west-1")).isFalse();
    }

    @Test
    void preferAllowsFallbackButReportsPreference() {
        RegionConstraint constraint = new RegionConstraint(RegionMode.PREFER, "eu-west-1");

        assertThat(constraint.allows("us-west-1")).isTrue();
        assertThat(constraint.prefers("eu-west-1")).isTrue();
        assertThat(constraint.prefers("us-west-1")).isFalse();
    }

    @Test
    void detectsMissingRequiredRegion() {
        assertThat(new RegionConstraint(RegionMode.REQUIRE, " ").missingRequiredRegion()).isTrue();
        assertThat(new RegionConstraint(RegionMode.ANY, null).missingRequiredRegion()).isFalse();
    }
}
