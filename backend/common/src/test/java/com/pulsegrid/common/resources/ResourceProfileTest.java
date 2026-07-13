package com.pulsegrid.common.resources;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResourceProfileTest {
    @Test
    void fitsWhenCapacityCanSatisfyAllRequestedResources() {
        ResourceProfile capacity = ResourceProfile.of(8, 16384, 4096);

        assertThat(capacity.fits(ResourceProfile.of(4, 4096, 1024))).isTrue();
        assertThat(capacity.remainingCpuAfter(ResourceProfile.of(4, 4096, null))).isEqualTo(4);
        assertThat(capacity.remainingMemoryMbAfter(ResourceProfile.of(4, 4096, null))).isEqualTo(12288);
    }

    @Test
    void treatsMissingCapacityAsInsufficient() {
        ResourceProfile unknownCapacity = new ResourceProfile(null, null, null);

        assertThat(unknownCapacity.fits(ResourceProfile.of(1, 512, null))).isFalse();
    }

    @Test
    void zeroVramDoesNotRequireGpuCapacity() {
        ResourceProfile cpuOnlyCapacity = ResourceProfile.of(2, 2048, null);

        assertThat(cpuOnlyCapacity.fits(ResourceProfile.of(1, 512, 0))).isTrue();
        assertThat(ResourceProfile.of(1, 512, 0).requiresVram()).isFalse();
    }

    @Test
    void rejectsNegativeResourceValues() {
        assertThatThrownBy(() -> ResourceProfile.of(-1, 512, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cpu");
    }
}
