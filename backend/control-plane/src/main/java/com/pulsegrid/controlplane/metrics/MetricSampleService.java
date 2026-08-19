package com.pulsegrid.controlplane.metrics;

import com.pulsegrid.controlplane.cluster.ClusterReader;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class MetricSampleService {
    private static final Set<String> TYPES = Set.of("cluster", "worker");
    private static final Set<String> METRICS = Set.of(
            "cpu_used", "memory_used_mb", "queue_depth", "running_attempts",
            "cpu_allocated", "memory_allocated_mb", "cpu_physical_percent",
            "memory_physical_mb", "heartbeat_age_seconds");
    private static final Duration RAW_RETENTION = Duration.ofHours(25);
    private static final Duration ROLLUP_RETENTION = Duration.ofDays(30);

    private final NamedParameterJdbcTemplate jdbc;
    private final ClusterReader clusters;
    private final WorkerRegistry workers;
    private final Clock clock;

    public MetricSampleService(NamedParameterJdbcTemplate jdbc, ClusterReader clusters,
                               WorkerRegistry workers, Clock clock) {
        this.jdbc = jdbc;
        this.clusters = clusters;
        this.workers = workers;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.metrics.sample-ms:5000}")
    @Transactional
    public void sample() {
        Instant now = clock.instant();
        clusters.list().forEach(cluster -> {
            insert("cluster", cluster.clusterId(), "cpu_used",
                    Math.max(0, value(cluster.totalCpu()) - value(cluster.availableCpu())), now);
            insert("cluster", cluster.clusterId(), "memory_used_mb",
                    Math.max(0, value(cluster.totalMemoryMb()) - value(cluster.availableMemoryMb())), now);
            insert("cluster", cluster.clusterId(), "queue_depth", cluster.queueDepth(), now);
            insert("cluster", cluster.clusterId(), "running_attempts", cluster.runningAttemptCount(), now);
        });
        workers.list().forEach(worker -> {
            double allocatedCpu = Math.max(0, worker.totalCpu() - worker.availableCpu());
            double allocatedMemory = Math.max(0, worker.totalMemoryMb() - worker.availableMemoryMb());
            insert("worker", worker.workerId(), "cpu_used", allocatedCpu, now);
            insert("worker", worker.workerId(), "memory_used_mb", allocatedMemory, now);
            insert("worker", worker.workerId(), "cpu_allocated", allocatedCpu, now);
            insert("worker", worker.workerId(), "memory_allocated_mb", allocatedMemory, now);
            insert("worker", worker.workerId(), "cpu_physical_percent", worker.physicalCpuPercent(), now);
            insert("worker", worker.workerId(), "memory_physical_mb", worker.physicalMemoryUsedMb(), now);
            insert("worker", worker.workerId(), "running_attempts", worker.activeAttempts().size(), now);
            if (worker.receivedAt() != null) {
                double age = Math.max(0, Duration.between(worker.receivedAt(), now).toMillis() / 1000.0);
                insert("worker", worker.workerId(), "heartbeat_age_seconds", age, now);
            }
        });
    }

    @Scheduled(cron = "0 * * * * *")
    @Transactional
    public void rollUp() {
        Instant completeMinute = clock.instant().truncatedTo(ChronoUnit.MINUTES);
        Instant from = completeMinute.minus(Duration.ofHours(2));
        var values = new MapSqlParameterSource()
                .addValue("from", Timestamp.from(from))
                .addValue("to", Timestamp.from(completeMinute));
        jdbc.update("""
                INSERT INTO metric_rollups
                    (scope_type,scope_id,metric,bucket_at,average_value,minimum_value,maximum_value,sample_count)
                SELECT scope_type,scope_id,metric,date_trunc('minute',sampled_at),
                       avg(value),min(value),max(value),count(*)
                FROM metric_samples
                WHERE sampled_at>=:from AND sampled_at<:to
                GROUP BY scope_type,scope_id,metric,date_trunc('minute',sampled_at)
                ON CONFLICT (scope_type,scope_id,metric,bucket_at) DO UPDATE SET
                    average_value=excluded.average_value,
                    minimum_value=excluded.minimum_value,
                    maximum_value=excluded.maximum_value,
                    sample_count=excluded.sample_count
                """, values);
    }

    @Scheduled(cron = "0 15 * * * *")
    @Transactional
    public void retain() {
        Instant now = clock.instant();
        jdbc.update("DELETE FROM metric_samples WHERE sampled_at<:cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(now.minus(RAW_RETENTION))));
        jdbc.update("DELETE FROM metric_rollups WHERE bucket_at<:cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(now.minus(ROLLUP_RETENTION))));
    }

    public Series range(String type, UUID id, String metric, Instant from, Instant to,
                        int resolutionSeconds, int maxPoints) {
        if (!TYPES.contains(type) || !METRICS.contains(metric)) {
            throw new IllegalArgumentException("Unsupported metric scope or name.");
        }
        Duration range = from == null || to == null ? Duration.ZERO : Duration.between(from, to);
        if (from == null || to == null || !from.isBefore(to) || range.compareTo(ROLLUP_RETENTION) > 0) {
            throw new IllegalArgumentException("Metric range must be positive and at most 30 days.");
        }
        int resolution = Math.min(Math.max(resolutionSeconds, 5), 86_400);
        int limit = Math.min(Math.max(maxPoints, 1), 500);
        return range.compareTo(Duration.ofHours(24)) <= 0
                ? rawSeries(type, id, metric, from, to, resolution, limit)
                : rollupSeries(type, id, metric, from, to, resolution, limit);
    }

    private Series rawSeries(String type, UUID id, String metric, Instant from, Instant to,
                             int resolution, int limit) {
        var parameters = parameters(type, id, metric, from, to, resolution, limit);
        List<Point> points = jdbc.query("""
                SELECT to_timestamp(floor(extract(epoch FROM sampled_at)/:seconds)*:seconds) bucket,
                       avg(value) value,count(*) samples
                FROM metric_samples
                WHERE scope_type=:type AND scope_id=:id AND metric=:metric
                  AND sampled_at>=:from AND sampled_at<=:to
                GROUP BY bucket ORDER BY bucket LIMIT :limit
                """, parameters, (rs, row) -> new Point(
                rs.getTimestamp(1).toInstant(), rs.getDouble(2), rs.getInt(3)));
        return new Series(type, id, metric, resolution, from, to, points);
    }

    private Series rollupSeries(String type, UUID id, String metric, Instant from, Instant to,
                                int resolution, int limit) {
        var parameters = parameters(type, id, metric, from, to, resolution, limit);
        List<Point> points = jdbc.query("""
                SELECT to_timestamp(floor(extract(epoch FROM bucket_at)/:seconds)*:seconds) bucket,
                       sum(average_value*sample_count)/sum(sample_count) value,sum(sample_count) samples
                FROM metric_rollups
                WHERE scope_type=:type AND scope_id=:id AND metric=:metric
                  AND bucket_at>=:from AND bucket_at<=:to
                GROUP BY bucket ORDER BY bucket LIMIT :limit
                """, parameters, (rs, row) -> new Point(
                rs.getTimestamp(1).toInstant(), rs.getDouble(2), rs.getInt(3)));
        return new Series(type, id, metric, resolution, from, to, points);
    }

    private MapSqlParameterSource parameters(String type, UUID id, String metric, Instant from, Instant to,
                                              int resolution, int limit) {
        return new MapSqlParameterSource()
                .addValue("type", type).addValue("id", id).addValue("metric", metric)
                .addValue("from", Timestamp.from(from)).addValue("to", Timestamp.from(to))
                .addValue("seconds", resolution).addValue("limit", limit);
    }

    private void insert(String type, UUID id, String metric, double value, Instant at) {
        jdbc.update("""
                INSERT INTO metric_samples(scope_type,scope_id,metric,value,sampled_at)
                VALUES (:type,:id,:metric,:value,:at) ON CONFLICT DO NOTHING
                """, new MapSqlParameterSource().addValue("type", type).addValue("id", id)
                .addValue("metric", metric).addValue("value", value).addValue("at", Timestamp.from(at)));
    }

    private static int value(Integer value) {
        return value == null ? 0 : value;
    }

    public record Point(Instant at, double value, int samples) {
    }

    public record Series(String scopeType, UUID scopeId, String metric, int resolutionSeconds,
                         Instant from, Instant to, List<Point> points) {
    }
}
