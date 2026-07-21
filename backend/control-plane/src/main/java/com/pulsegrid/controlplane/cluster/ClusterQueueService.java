package com.pulsegrid.controlplane.cluster;

import com.pulsegrid.controlplane.api.BadRequestException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ClusterQueueService {
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public ClusterQueueService(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public QueuePage list(UUID userId, ClusterView cluster, String query, String priority,
                          String resources, String jobType, String sort, int page, int size) {
        if (page < 0) throw new BadRequestException("Page must be zero or greater.");
        if (size < 1 || size > 100) throw new BadRequestException("Size must be between 1 and 100.");
        String priorityFilter = normalized(priority, "all");
        String resourceFilter = normalized(resources, "all");
        String typeFilter = normalized(jobType, "all");
        String sortValue = normalized(sort, "oldest");
        if (!List.of("all", "high", "medium", "low").contains(priorityFilter))
            throw new BadRequestException("Unsupported queue priority filter.");
        if (!List.of("all", "small", "medium", "large").contains(resourceFilter))
            throw new BadRequestException("Unsupported queue resource filter.");
        if (!List.of("oldest", "newest", "priority").contains(sortValue))
            throw new BadRequestException("Unsupported queue sort.");

        StringBuilder where = new StringBuilder("""
                WHERE s.user_id=:userId
                  AND j.status IN ('QUEUED','RETRYING')
                  AND (s.region_mode<>'REQUIRE' OR s.preferred_region=:region)
                  AND s.requested_cpu<=:totalCpu
                  AND s.requested_memory_mb<=:totalMemory
                """);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("region", cluster.region())
                .addValue("totalCpu", cluster.totalCpu() == null ? Integer.MAX_VALUE : cluster.totalCpu())
                .addValue("totalMemory", cluster.totalMemoryMb() == null ? Integer.MAX_VALUE : cluster.totalMemoryMb());
        if (query != null && !query.isBlank()) {
            where.append(" AND (lower(s.name) LIKE :query ESCAPE '\\' OR lower(j.id::text) LIKE :query ESCAPE '\\')");
            parameters.addValue("query", "%" + escapeLike(query.trim().toLowerCase(Locale.ROOT)) + "%");
        }
        switch (priorityFilter) {
            case "high" -> where.append(" AND s.priority>=10");
            case "medium" -> where.append(" AND s.priority BETWEEN 5 AND 9");
            case "low" -> where.append(" AND s.priority<5");
            default -> { }
        }
        switch (resourceFilter) {
            case "small" -> where.append(" AND s.requested_cpu<=2");
            case "medium" -> where.append(" AND s.requested_cpu BETWEEN 3 AND 4");
            case "large" -> where.append(" AND s.requested_cpu>=5");
            default -> { }
        }
        if (!"all".equals(typeFilter)) {
            where.append(" AND lower(coalesce(s.tags->>'jobType',s.tags->>'type',''))=:jobType");
            parameters.addValue("jobType", typeFilter);
        }
        String orderBy = switch (sortValue) {
            case "newest" -> "j.queued_at DESC, j.id DESC";
            case "priority" -> "s.priority DESC, j.queued_at ASC, j.id ASC";
            default -> "j.queued_at ASC, j.id ASC";
        };
        String from = " FROM jobs j JOIN job_submissions s ON s.id=j.submission_id ";
        Long total = jdbc.queryForObject("SELECT count(*)" + from + where, parameters, Long.class);
        parameters.addValue("limit", size).addValue("offset", Math.multiplyExact((long) page, size));
        Instant now = clock.instant();
        List<QueueItem> items = jdbc.query("""
                SELECT j.id,s.name,s.priority,j.queued_at,s.requested_cpu,s.requested_memory_mb,
                       coalesce(s.tags->>'jobType',s.tags->>'type','General') job_type
                """ + from + where + " ORDER BY " + orderBy + " LIMIT :limit OFFSET :offset",
                parameters, (resultSet, row) -> {
                    Instant queuedAt = instant(resultSet.getTimestamp("queued_at"));
                    long waitSeconds = queuedAt == null ? 0 : Math.max(0, java.time.Duration.between(queuedAt, now).toSeconds());
                    return new QueueItem(
                            resultSet.getObject("id", UUID.class),
                            resultSet.getString("name"),
                            resultSet.getInt("priority"),
                            queuedAt,
                            waitSeconds,
                            resultSet.getInt("requested_cpu"),
                            resultSet.getInt("requested_memory_mb"),
                            resultSet.getString("job_type"));
                });
        long count = total == null ? 0 : total;
        return new QueuePage(items, page, size, count, (int) Math.ceil((double) count / size), sortValue);
    }

    private String normalized(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim().toLowerCase(Locale.ROOT);
    }

    private String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    public record QueueItem(UUID id, String name, int priority, Instant queuedAt, long waitSeconds,
                            int requestedCpu, int requestedMemoryMb, String jobType) {}
    public record QueuePage(List<QueueItem> items, int page, int size, long totalItems,
                            int totalPages, String sort) {}
}
