package com.pulsegrid.controlplane.cluster.configuration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ClusterConfigurationServiceTest {
    @Test
    void onlyKilledWorkersReleaseConfiguredClusterCapacity() {
        assertThat(counts("READY")).isTrue();
        assertThat(counts("HEALTHY")).isTrue();
        assertThat(counts("UNKNOWN")).isTrue();
        assertThat(counts("DRAINING")).isTrue();
        assertThat(counts("DRAINED")).isTrue();
        assertThat(counts("OFFLINE")).isTrue();
        assertThat(counts("KILLING")).isTrue();
        assertThat(counts("KILLED")).isFalse();
    }

    private boolean counts(String status) {
        return ClusterConfigurationService.countsTowardCapacity(
                new ClusterConfigurationService.WorkerRow(
                        UUID.randomUUID(), "worker-test", status, false,
                        2, 2048, 0, "", true, false));
    }
}
