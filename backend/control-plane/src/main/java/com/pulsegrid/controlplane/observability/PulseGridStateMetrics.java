package com.pulsegrid.controlplane.observability;

import io.micrometer.core.instrument.MeterRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistryProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Low-cardinality snapshots for state that is authoritative in PostgreSQL.
 * Transition counters and timers belong at the service that performs the transition.
 */
@Component
public class PulseGridStateMetrics {
    private static final Logger LOGGER = LoggerFactory.getLogger(PulseGridStateMetrics.class);

    private final JdbcTemplate jdbc;
    private final long workerStaleAfterSeconds;
    private final AtomicLong queued = new AtomicLong();
    private final AtomicLong running = new AtomicLong();
    private final AtomicLong retries = new AtomicLong();
    private final AtomicLong deadLetters = new AtomicLong();
    private final AtomicLong outboxPending = new AtomicLong();
    private final AtomicLong outboxOldestAgeSeconds = new AtomicLong();
    private final AtomicLong workersFresh = new AtomicLong();
    private final AtomicLong workersStale = new AtomicLong();
    private final AtomicLong activeAllocations = new AtomicLong();
    private final AtomicLong refreshAgeSeconds = new AtomicLong(Long.MAX_VALUE);
    private final AtomicBoolean refreshFailureLogged = new AtomicBoolean();
    private volatile long lastSuccessfulRefreshEpochSeconds;

    public PulseGridStateMetrics(
            JdbcTemplate jdbc,
            MeterRegistry registry,
            WorkerRegistryProperties workerRegistryProperties
    ) {
        this.jdbc = jdbc;
        this.workerStaleAfterSeconds = workerRegistryProperties.getStaleAfter().toSeconds();
        registry.gauge("pulsegrid.jobs.queued", queued);
        registry.gauge("pulsegrid.attempts.running", running);
        registry.gauge("pulsegrid.jobs.retrying", retries);
        registry.gauge("pulsegrid.jobs.dead_letter", deadLetters);
        registry.gauge("pulsegrid.outbox.pending", outboxPending);
        registry.gauge("pulsegrid.outbox.oldest_pending_age_seconds", outboxOldestAgeSeconds);
        registry.gauge("pulsegrid.workers.fresh", workersFresh);
        registry.gauge("pulsegrid.workers.stale", workersStale);
        registry.gauge("pulsegrid.allocations.active", activeAllocations);
        registry.gauge("pulsegrid.metrics.state_refresh_age_seconds", refreshAgeSeconds);
    }

    @Scheduled(fixedDelayString = "${pulsegrid.metrics.state-refresh-ms:5000}")
    public void refresh() {
        long now = System.currentTimeMillis() / 1000;
        try {
            queued.set(count("SELECT count(*) FROM jobs WHERE status IN ('QUEUED','CREATED')"));
            running.set(count("SELECT count(*) FROM job_attempts WHERE status IN ('STARTING','RUNNING')"));
            retries.set(count("SELECT count(*) FROM jobs WHERE status='RETRYING'"));
            deadLetters.set(count("SELECT count(*) FROM jobs WHERE status='DEAD_LETTER'"));
            outboxPending.set(count("SELECT count(*) FROM outbox_events WHERE status IN ('PENDING','FAILED')"));
            outboxOldestAgeSeconds.set(count("""
                    SELECT COALESCE(EXTRACT(EPOCH FROM (now() - min(created_at)))::bigint, 0)
                    FROM outbox_events WHERE status IN ('PENDING','FAILED')
                    """));
            workersFresh.set(count(
                    "SELECT count(*) FROM workers WHERE last_seen_at >= now() - make_interval(secs => ?)",
                    workerStaleAfterSeconds));
            workersStale.set(count(
                    "SELECT count(*) FROM workers WHERE last_seen_at IS NULL OR last_seen_at < now() - make_interval(secs => ?)",
                    workerStaleAfterSeconds));
            activeAllocations.set(count("SELECT count(*) FROM resource_allocations WHERE active"));
            lastSuccessfulRefreshEpochSeconds = now;
            refreshAgeSeconds.set(0);
            if (refreshFailureLogged.compareAndSet(true, false)) {
                LOGGER.info("PulseGrid state metric refresh recovered.");
            }
        } catch (RuntimeException exception) {
            refreshAgeSeconds.set(lastSuccessfulRefreshEpochSeconds == 0
                    ? Long.MAX_VALUE
                    : Math.max(0, now - lastSuccessfulRefreshEpochSeconds));
            if (refreshFailureLogged.compareAndSet(false, true)) {
                LOGGER.warn("PulseGrid state metric refresh failed; retaining the last successful snapshot.", exception);
            }
        }
    }

    private long count(String sql, Object... arguments) {
        Long value = jdbc.queryForObject(sql, Long.class, arguments);
        return value == null ? 0 : value;
    }
}
