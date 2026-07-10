package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WorkerSnapshotTest {

    @Test
    void withStatusTreatsNullTagsAsEmpty() {
        WorkerSnapshot snapshot = new WorkerSnapshot(
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                1,
                WorkerStatus.HEALTHY,
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                null,
                Instant.parse("2026-06-20T12:00:00Z"),
                Instant.parse("2026-06-20T12:00:01Z")
        );

        WorkerSnapshot updated = WorkerSnapshot.withStatus(snapshot, WorkerStatus.SUSPECT);

        assertThat(updated.status()).isEqualTo(WorkerStatus.SUSPECT);
        assertThat(updated.tags()).isEmpty();
    }
}
