package com.pulsegrid.controlplane.cluster;

import com.pulsegrid.controlplane.api.BadRequestException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ClusterPerformanceService {
    private static final List<String> METRICS = List.of(
            "average_wait_time", "throughput", "average_execution_time", "time_to_start", "retry_rate");
    private final NamedParameterJdbcTemplate jdbc;

    public ClusterPerformanceService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Performance performance(UUID clusterId, Instant from, Instant to, String selectedMetric) {
        if (from == null || to == null || !from.isBefore(to)
                || Duration.between(from, to).compareTo(Duration.ofDays(30)) > 0)
            throw new BadRequestException("Performance range must be positive and at most 30 days.");
        if (!METRICS.contains(selectedMetric))
            throw new BadRequestException("Unsupported cluster performance metric.");
        Duration period = Duration.between(from, to);
        Instant previousFrom = from.minus(period);
        List<LifecycleRow> rows = jdbc.query("""
                SELECT j.id job_id,j.current_attempt_id,j.queued_at,j.routed_at,
                       j.started_at job_started,j.finished_at job_finished,
                       a.id attempt_id,a.attempt_number,a.created_at attempt_created,
                       a.started_at attempt_started,a.finished_at attempt_finished
                FROM job_attempts a
                JOIN jobs j ON j.id=a.job_id
                WHERE a.cluster_id=:clusterId
                  AND coalesce(a.finished_at,a.started_at,a.created_at)>=:previousFrom
                  AND coalesce(a.finished_at,a.started_at,a.created_at)<=:to
                ORDER BY a.created_at
                """, new MapSqlParameterSource()
                        .addValue("clusterId", clusterId)
                        .addValue("previousFrom", Timestamp.from(previousFrom))
                        .addValue("to", Timestamp.from(to)),
                (resultSet, row) -> new LifecycleRow(
                        resultSet.getObject("job_id", UUID.class),
                        resultSet.getObject("current_attempt_id", UUID.class),
                        instant(resultSet.getTimestamp("queued_at")),
                        instant(resultSet.getTimestamp("routed_at")),
                        instant(resultSet.getTimestamp("job_started")),
                        instant(resultSet.getTimestamp("job_finished")),
                        resultSet.getObject("attempt_id", UUID.class),
                        resultSet.getInt("attempt_number"),
                        instant(resultSet.getTimestamp("attempt_created")),
                        instant(resultSet.getTimestamp("attempt_started")),
                        instant(resultSet.getTimestamp("attempt_finished"))));

        List<Observation> current = observations(rows, from, to, selectedMetric);
        List<Observation> previous = observations(rows, previousFrom, from, selectedMetric);
        double averageWait = aggregate(rows, from, to, "average_wait_time", period);
        double throughput = aggregate(rows, from, to, "throughput", period);
        double averageExecution = aggregate(rows, from, to, "average_execution_time", period);
        double timeToStart = aggregate(rows, from, to, "time_to_start", period);
        double retryRate = aggregate(rows, from, to, "retry_rate", period);
        double currentValue = aggregateObservations(current, selectedMetric, period);
        double previousValue = aggregateObservations(previous, selectedMetric, period);
        int buckets = period.compareTo(Duration.ofHours(2)) <= 0 ? 24
                : period.compareTo(Duration.ofDays(1)) <= 0 ? 24 : period.compareTo(Duration.ofDays(7)) <= 0 ? 28 : 30;
        List<Point> points = bucket(current, selectedMetric, from, to, buckets);
        double peak = points.stream().mapToDouble(Point::value).max().orElse(0);
        double latest = points.isEmpty() ? 0 : points.get(points.size() - 1).value();
        double change = previousValue == 0 ? 0 : ((currentValue - previousValue) / previousValue) * 100;
        return new Performance(from, to, selectedMetric,
                new Summary(averageWait, throughput, averageExecution, timeToStart, retryRate),
                points, peak, latest, change);
    }

    private List<Observation> observations(List<LifecycleRow> rows, Instant from, Instant to, String metric) {
        List<Observation> result = new ArrayList<>();
        Map<UUID, LifecycleRow> jobs = new LinkedHashMap<>();
        rows.stream().filter(LifecycleRow::isCurrentAttempt)
                .forEach(row -> jobs.putIfAbsent(row.jobId(), row));
        if (metric.equals("average_wait_time")) {
            jobs.values().forEach(row -> addDuration(result, row.routedAt(), row.queuedAt(), from, to));
        } else if (metric.equals("throughput")) {
            jobs.values().forEach(row -> addValue(result, row.jobFinished(), 1, from, to));
        } else if (metric.equals("average_execution_time")) {
            rows.forEach(row -> addDuration(result, row.attemptFinished(), row.attemptStarted(), from, to));
        } else if (metric.equals("time_to_start")) {
            jobs.values().forEach(row -> addDuration(result, row.jobStarted(), row.queuedAt(), from, to));
        } else {
            rows.forEach(row -> addValue(result, row.attemptCreated(), row.attemptNumber() > 1 ? 100 : 0, from, to));
        }
        return result;
    }

    private double aggregate(List<LifecycleRow> rows, Instant from, Instant to, String metric, Duration period) {
        return aggregateObservations(observations(rows, from, to, metric), metric, period);
    }

    private double aggregateObservations(List<Observation> observations, String metric, Duration period) {
        if (observations.isEmpty()) return 0;
        if (metric.equals("throughput"))
            return observations.size() / Math.max(1d, period.toSeconds() / 60d);
        return observations.stream().mapToDouble(Observation::value).average().orElse(0);
    }

    private List<Point> bucket(List<Observation> observations, String metric, Instant from, Instant to, int count) {
        long bucketMillis = Math.max(1, Duration.between(from, to).toMillis() / count);
        Map<Integer, List<Double>> grouped = new LinkedHashMap<>();
        observations.forEach(observation -> {
            int index = (int) Math.min(count - 1, Math.max(0,
                    Duration.between(from, observation.at()).toMillis() / bucketMillis));
            grouped.computeIfAbsent(index, ignored -> new ArrayList<>()).add(observation.value());
        });
        List<Point> points = new ArrayList<>();
        grouped.forEach((index, values) -> {
            double value = metric.equals("throughput")
                    ? values.size() / Math.max(1d, bucketMillis / 60_000d)
                    : values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            points.add(new Point(from.plusMillis(index * bucketMillis), value));
        });
        points.sort(Comparator.comparing(Point::at));
        return points;
    }

    private void addDuration(List<Observation> target, Instant eventAt, Instant startAt, Instant from, Instant to) {
        if (eventAt != null && startAt != null && !eventAt.isBefore(from) && eventAt.isBefore(to))
            target.add(new Observation(eventAt, Math.max(0, Duration.between(startAt, eventAt).toSeconds())));
    }

    private void addValue(List<Observation> target, Instant eventAt, double value, Instant from, Instant to) {
        if (eventAt != null && !eventAt.isBefore(from) && eventAt.isBefore(to))
            target.add(new Observation(eventAt, value));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private record LifecycleRow(UUID jobId, UUID currentAttemptId, Instant queuedAt, Instant routedAt, Instant jobStarted,
                                Instant jobFinished, UUID attemptId, int attemptNumber, Instant attemptCreated,
                                Instant attemptStarted, Instant attemptFinished) {
        boolean isCurrentAttempt() {
            return attemptId.equals(currentAttemptId);
        }
    }
    private record Observation(Instant at, double value) {}
    public record Point(Instant at, double value) {}
    public record Summary(double averageWaitSeconds, double throughputJobsPerMinute,
                          double averageExecutionSeconds, double averageTimeToStartSeconds,
                          double retryRatePercent) {}
    public record Performance(Instant from, Instant to, String selectedMetric, Summary summary,
                              List<Point> points, double peak, double latest, double changePercent) {}
}
