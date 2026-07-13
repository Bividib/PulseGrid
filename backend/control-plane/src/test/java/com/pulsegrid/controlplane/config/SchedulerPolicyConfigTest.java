package com.pulsegrid.controlplane.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchedulerPolicyConfigTest {
    private final SchedulerPolicyConfig config = new SchedulerPolicyConfig();

    @Test
    void rejectsUnknownPoliciesInsteadOfFallingBack() {
        assertThatThrownBy(() -> config.jobPolicy("mystery", 300))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> config.localPolicy("mystery"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveAgingIntervalsAtStartup() {
        assertThatThrownBy(() -> config.jobPolicy("priority-aging", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");
    }
}
