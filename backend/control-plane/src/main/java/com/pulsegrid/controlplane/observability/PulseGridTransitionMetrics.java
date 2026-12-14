package com.pulsegrid.controlplane.observability;

import com.pulsegrid.controlplane.cluster.regional.AttemptLifecycleResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementStatus;
import com.pulsegrid.controlplane.jobs.JobCancellationStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Records service-boundary transitions with a deliberately finite tag vocabulary.
 * Identifiers, user input, destinations, and exception details must never be passed
 * to this component.
 */
@Component
public class PulseGridTransitionMetrics {
    private static final Set<String> JOB_POLICIES = Set.of(
            "fifo", "priority-aging", "shortest-job-first", "least-slack"
    );
    private static final Set<String> CLUSTER_POLICIES = Set.of("best-fit", "spread");
    private static final Set<String> LOCAL_POLICIES = Set.of("least-loaded", "best-fit", "spread");

    private final MeterRegistry registry;
    private final String jobPolicy;
    private final String clusterPolicy;
    private final String localPolicy;
    private final AtomicInteger realtimeActiveSessions = new AtomicInteger();
    private final DistributionSummary outboxPublishAttempts;
    private final Timer realtimeProjectionLag;

    public PulseGridTransitionMetrics(
            MeterRegistry registry,
            @Value("${pulsegrid.scheduler.job-policy:fifo}") String jobPolicy,
            @Value("${pulsegrid.scheduler.cluster-policy:best-fit}") String clusterPolicy,
            @Value("${pulsegrid.scheduler.local-policy:least-loaded}") String localPolicy
    ) {
        this.registry = registry;
        this.jobPolicy = requirePolicy("job", jobPolicy, JOB_POLICIES);
        this.clusterPolicy = requirePolicy("cluster", clusterPolicy, CLUSTER_POLICIES);
        this.localPolicy = requirePolicy("local", localPolicy, LOCAL_POLICIES);
        this.outboxPublishAttempts = DistributionSummary.builder("pulsegrid.outbox.publish.attempts")
                .baseUnit("attempts")
                .description("Number of broker publish attempts made for claimed outbox messages")
                .register(registry);
        this.realtimeProjectionLag = Timer.builder("pulsegrid.realtime.projection.lag")
                .description("Age of a projected event when realtime processing completes")
                .register(registry);
        registry.gauge("pulsegrid.realtime.sessions.active", realtimeActiveSessions);
    }

    public void schedulerRouted() {
        schedulerDecision("routed");
    }

    public void schedulerNoEligibleJob() {
        schedulerDecision("no_eligible_job");
    }

    public void schedulerNoEligibleCluster() {
        schedulerDecision("no_eligible_cluster");
    }

    public void schedulerFailed() {
        schedulerDecision("failed");
    }

    public void placementCompleted(RegionalPlacementStatus status) {
        String outcome = switch (status) {
            case ASSIGNED, ALREADY_ASSIGNED -> "assigned";
            case STALE_COMMAND -> "ignored";
            case NO_ELIGIBLE_WORKER, WORKER_NOT_AVAILABLE, INSUFFICIENT_CAPACITY -> "rejected";
        };
        counter(
                "pulsegrid.placement.attempts",
                "policy", localPolicy,
                "outcome", outcome,
                "reason", status.name().toLowerCase(Locale.ROOT)
        ).increment();
    }

    public void cancellationCompleted(JobCancellationStatus status) {
        String outcome = switch (status) {
            case CANCELLED -> "completed";
            case REQUESTED -> "requested";
            case DUPLICATE -> "duplicate";
            case CONFLICT, NOT_FOUND -> "failed";
        };
        counter(
                "pulsegrid.cancellations",
                "outcome", outcome,
                "reason", status.name().toLowerCase(Locale.ROOT)
        ).increment();
    }

    public void attemptStarted(AttemptLifecycleResult result) {
        lifecycle("started", result);
    }

    public void attemptCompleted(AttemptLifecycleResult result) {
        lifecycle("completed", result);
    }

    public void attemptFailed(AttemptLifecycleResult result) {
        lifecycle("failed", result);
    }

    public void attemptCancelled(AttemptLifecycleResult result) {
        lifecycle("cancelled", result);
    }

    public void attemptLost(AttemptLifecycleResult result) {
        lifecycle("lost", result);
    }

    public void retryScheduled() {
        counter("pulsegrid.retries", "outcome", "scheduled").increment();
    }

    public void retryExhausted() {
        counter("pulsegrid.retries", "outcome", "exhausted").increment();
        counter("pulsegrid.dead_letters", "outcome", "created").increment();
    }

    public void outboxPublished(int priorAttempts) {
        outboxPublishAttempts.record(priorAttempts + 1L);
        counter("pulsegrid.outbox.publish", "outcome", "succeeded").increment();
    }

    public void outboxPublishFailed(int priorAttempts) {
        outboxPublishAttempts.record(priorAttempts + 1L);
        counter("pulsegrid.outbox.publish", "outcome", "failed").increment();
    }

    public void realtimeProjectionDelivered(Duration lag) {
        realtimeProjectionLag.record(nonNegative(lag));
        counter("pulsegrid.realtime.projections", "outcome", "delivered").increment();
    }

    public void realtimeProjectionFailed() {
        counter("pulsegrid.realtime.projections", "outcome", "failed").increment();
    }

    public void realtimeSessionOpened() {
        realtimeActiveSessions.incrementAndGet();
    }

    public void realtimeSessionClosed() {
        realtimeActiveSessions.updateAndGet(current -> Math.max(0, current - 1));
    }

    public void realtimeDeliveryFailed() {
        counter("pulsegrid.realtime.delivery.failures").increment();
    }

    private void schedulerDecision(String outcome) {
        counter(
                "pulsegrid.scheduler.decisions",
                "job_policy", jobPolicy,
                "cluster_policy", clusterPolicy,
                "outcome", outcome
        ).increment();
    }

    private void lifecycle(String transition, AttemptLifecycleResult result) {
        counter(
                "pulsegrid.attempt.lifecycle",
                "transition", transition,
                "outcome", result.status().name().toLowerCase(Locale.ROOT)
        ).increment();
    }

    private Counter counter(String name, String... tags) {
        return registry.counter(name, tags);
    }

    private String requirePolicy(String kind, String policy, Set<String> allowed) {
        if (!allowed.contains(policy)) {
            throw new IllegalArgumentException("Unknown " + kind + " metric policy: " + policy);
        }
        return policy;
    }

    private Duration nonNegative(Duration duration) {
        return duration.isNegative() ? Duration.ZERO : duration;
    }
}
