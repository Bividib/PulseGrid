package com.pulsegrid.controlplane.observability;

import com.pulsegrid.controlplane.cluster.regional.AttemptLifecycleResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementStatus;
import com.pulsegrid.controlplane.jobs.JobCancellationStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PulseGridTransitionMetricsTest {
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PulseGridTransitionMetrics metrics = new PulseGridTransitionMetrics(
            registry,
            "fifo",
            "best-fit",
            "least-loaded"
    );

    @Test
    void recordsTransitionCountersTimersAndGaugesWithFixedTags() {
        metrics.schedulerRouted();
        metrics.schedulerNoEligibleCluster();
        metrics.placementCompleted(RegionalPlacementStatus.ASSIGNED);
        metrics.placementCompleted(RegionalPlacementStatus.INSUFFICIENT_CAPACITY);
        metrics.cancellationCompleted(JobCancellationStatus.REQUESTED);
        metrics.cancellationCompleted(JobCancellationStatus.CANCELLED);
        metrics.attemptStarted(recordedLifecycle());
        metrics.attemptFailed(AttemptLifecycleResult.duplicate(UUID.randomUUID(), UUID.randomUUID(), "ignored"));
        metrics.retryScheduled();
        metrics.retryExhausted();
        metrics.outboxPublished(0);
        metrics.outboxPublishFailed(2);
        metrics.realtimeSessionOpened();
        metrics.realtimeSessionOpened();
        metrics.realtimeSessionClosed();
        metrics.realtimeProjectionDelivered(Duration.ofSeconds(3));
        metrics.realtimeProjectionFailed();
        metrics.realtimeDeliveryFailed();

        assertThat(counter("pulsegrid.scheduler.decisions", "outcome", "routed")).isEqualTo(1);
        assertThat(counter("pulsegrid.scheduler.decisions", "outcome", "no_eligible_cluster")).isEqualTo(1);
        assertThat(counter("pulsegrid.placement.attempts", "reason", "assigned")).isEqualTo(1);
        assertThat(counter("pulsegrid.placement.attempts", "reason", "insufficient_capacity")).isEqualTo(1);
        assertThat(counter("pulsegrid.cancellations", "outcome", "requested")).isEqualTo(1);
        assertThat(counter("pulsegrid.cancellations", "outcome", "completed")).isEqualTo(1);
        assertThat(counter("pulsegrid.attempt.lifecycle", "transition", "started")).isEqualTo(1);
        assertThat(counter("pulsegrid.attempt.lifecycle", "outcome", "duplicate")).isEqualTo(1);
        assertThat(counter("pulsegrid.retries", "outcome", "scheduled")).isEqualTo(1);
        assertThat(counter("pulsegrid.retries", "outcome", "exhausted")).isEqualTo(1);
        assertThat(counter("pulsegrid.dead_letters", "outcome", "created")).isEqualTo(1);
        assertThat(registry.get("pulsegrid.outbox.publish.attempts").summary().count()).isEqualTo(2);
        assertThat(registry.get("pulsegrid.outbox.publish.attempts").summary().totalAmount()).isEqualTo(4);
        assertThat(registry.get("pulsegrid.realtime.sessions.active").gauge().value()).isEqualTo(1);
        assertThat(registry.get("pulsegrid.realtime.projection.lag").timer().count()).isEqualTo(1);
        assertThat(counter("pulsegrid.realtime.projections", "outcome", "failed")).isEqualTo(1);
        assertThat(counter("pulsegrid.realtime.delivery.failures", null, null)).isEqualTo(1);

        assertThat(registry.getMeters())
                .flatMap(meter -> meter.getId().getTags())
                .allSatisfy(tag -> {
                    assertThat(tag.getKey()).isIn(
                            "job_policy", "cluster_policy", "policy", "outcome", "reason", "transition"
                    );
                    assertThat(tag.getValue()).doesNotContain("@").doesNotMatch(".*[0-9a-f]{8}-[0-9a-f-]{27,}.*");
                });
    }

    @Test
    void rejectsUnboundedPolicyValuesBeforeRegisteringDecisionMeters() {
        assertThatThrownBy(() -> new PulseGridTransitionMetrics(
                new SimpleMeterRegistry(),
                "user-supplied-policy",
                "best-fit",
                "least-loaded"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown job metric policy");
    }

    @Test
    void everyTransitionMeterUsesOnlyTheApprovedTagKeys() {
        metrics.schedulerFailed();
        metrics.placementCompleted(RegionalPlacementStatus.NO_ELIGIBLE_WORKER);
        metrics.cancellationCompleted(JobCancellationStatus.NOT_FOUND);
        metrics.attemptLost(recordedLifecycle());

        Set<String> approvedKeys = Set.of(
                "job_policy", "cluster_policy", "policy", "outcome", "reason", "transition"
        );
        assertThat(registry.getMeters())
                .flatMap(meter -> meter.getId().getTags())
                .extracting(io.micrometer.core.instrument.Tag::getKey)
                .allMatch(approvedKeys::contains);
    }

    private AttemptLifecycleResult recordedLifecycle() {
        return AttemptLifecycleResult.recorded(UUID.randomUUID(), UUID.randomUUID(), "recorded");
    }

    private double counter(String name, String tagKey, String tagValue) {
        if (tagKey == null) {
            return registry.get(name).counter().count();
        }
        return registry.get(name).tag(tagKey, tagValue).counter().count();
    }
}
