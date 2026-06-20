package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkerRegistryTest {
    private static final UUID WORKER_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID CLUSTER_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID SESSION_ID =
            UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");

    private final MutableClock clock = new MutableClock(NOW);
    private final WorkerRegistry registry = registry(clock);

    @Test
    void configuredWorkersAppearBeforeTheirFirstHeartbeat() {
        WorkerView worker = registry.list().getFirst();

        assertThat(worker.workerId()).isEqualTo(WORKER_ID);
        assertThat(worker.workerName()).isEqualTo("worker-eu-a");
        assertThat(worker.status()).isEqualTo(WorkerStatus.REGISTERED);
        assertThat(worker.stale()).isTrue();
        assertThat(worker.receivedAt()).isNull();
    }

    @Test
    void newerHeartbeatUpdatesStateUsingReceiptTime() {
        WorkerRegistryUpdate update = registry.recordHeartbeat(heartbeat(1, NOW.minusSeconds(30), 1));

        assertThat(update.accepted()).isTrue();
        assertThat(update.statusChanged()).isTrue();
        assertThat(update.snapshot().receivedAt()).isEqualTo(NOW);
        assertThat(update.snapshot().observedAt()).isEqualTo(NOW.minusSeconds(30));
        assertThat(registry.list().getFirst().stale()).isFalse();
    }

    @Test
    void duplicateAndOlderHeartbeatsCannotRegressState() {
        registry.recordHeartbeat(heartbeat(2, NOW, 1));

        WorkerRegistryUpdate duplicate = registry.recordHeartbeat(heartbeat(2, NOW.plusSeconds(1), 2));
        WorkerRegistryUpdate older = registry.recordHeartbeat(heartbeat(1, NOW.plusSeconds(2), 2));

        assertThat(duplicate.accepted()).isFalse();
        assertThat(older.accepted()).isFalse();
        assertThat(registry.get(WORKER_ID).heartbeatSequence()).isEqualTo(2);
        assertThat(registry.get(WORKER_ID).availableCpu()).isEqualTo(1);
    }

    @Test
    void workerBecomesStaleWhenNoHeartbeatArrivesWithinThreshold() {
        registry.recordHeartbeat(heartbeat(1, NOW, 2));

        clock.advance(Duration.ofSeconds(11));

        assertThat(registry.list().getFirst().stale()).isTrue();
    }

    @Test
    void replacementSessionCanRestartSequenceAfterExistingSessionIsStale() {
        registry.recordHeartbeat(heartbeat(5, NOW, 1));
        UUID replacementSession = UUID.fromString("30000000-0000-0000-0000-000000000002");

        WorkerRegistryUpdate earlyReplacement = registry.recordHeartbeat(
                heartbeat(replacementSession, 1, NOW.plusSeconds(1), 2)
        );
        clock.advance(Duration.ofSeconds(11));
        WorkerRegistryUpdate acceptedReplacement = registry.recordHeartbeat(
                heartbeat(replacementSession, 1, NOW.plusSeconds(11), 2)
        );

        assertThat(earlyReplacement.accepted()).isFalse();
        assertThat(acceptedReplacement.accepted()).isTrue();
        assertThat(registry.get(WORKER_ID).workerSessionId()).isEqualTo(replacementSession);
        assertThat(registry.get(WORKER_ID).heartbeatSequence()).isEqualTo(1);
    }

    @Test
    void mismatchedConfiguredIdentityIsRejected() {
        WorkerHeartbeatEvent heartbeat = new WorkerHeartbeatEvent(
                WORKER_ID,
                SESSION_ID,
                "worker-eu-renamed",
                "eu",
                1,
                "HEALTHY",
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                Map.of(),
                NOW
        );

        assertThatThrownBy(() -> registry.recordHeartbeat(heartbeat))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");
    }

    private WorkerRegistry registry(Clock clock) {
        ConfiguredWorker worker = new ConfiguredWorker(
                WORKER_ID,
                CLUSTER_ID,
                "worker-eu-a",
                "eu",
                WorkerStatus.REGISTERED,
                2,
                2048,
                null,
                Map.of("tier", "small")
        );
        WorkerRegistryProperties properties = new WorkerRegistryProperties();
        properties.setStaleAfter(Duration.ofSeconds(10));
        return new WorkerRegistry(() -> List.of(worker), properties, clock);
    }

    private WorkerHeartbeatEvent heartbeat(long sequence, Instant observedAt, int availableCpu) {
        return heartbeat(SESSION_ID, sequence, observedAt, availableCpu);
    }

    private WorkerHeartbeatEvent heartbeat(
            UUID sessionId,
            long sequence,
            Instant observedAt,
            int availableCpu
    ) {
        return new WorkerHeartbeatEvent(
                WORKER_ID,
                sessionId,
                "worker-eu-a",
                "eu",
                sequence,
                "HEALTHY",
                2,
                2048,
                null,
                availableCpu,
                1024,
                null,
                null,
                Map.of("tier", "small"),
                observedAt
        );
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant current) {
            this.current = current;
        }

        void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
