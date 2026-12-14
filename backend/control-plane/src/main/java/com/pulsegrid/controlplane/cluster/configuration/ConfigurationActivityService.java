package com.pulsegrid.controlplane.cluster.configuration;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ConfigurationActivityService {
    private final NamedParameterJdbcTemplate jdbc;

    public ConfigurationActivityService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ActivityPage forCluster(UUID clusterId, String query, int page, int size) {
        return search("a.cluster_id", clusterId, query, page, size);
    }

    public ActivityPage forWorker(UUID workerId, String query, int page, int size) {
        return search("a.worker_id", workerId, query, page, size);
    }

    private ActivityPage search(String scopeColumn, UUID scopeId, String suppliedQuery, int requestedPage,
                                int requestedSize) {
        int size = Math.max(1, Math.min(50, requestedSize));
        String query = suppliedQuery == null ? "" : suppliedQuery.trim();
        String pattern = "%" + query.toLowerCase() + "%";
        MapSqlParameterSource parameters = new MapSqlParameterSource("scopeId", scopeId)
                .addValue("query", query)
                .addValue("pattern", pattern);
        String where = """
                WHERE %s=:scopeId
                  AND (:query='' OR lower(a.activity_type) LIKE :pattern
                    OR lower(a.description) LIKE :pattern
                    OR lower(COALESCE(u.display_name,u.email,'PulseGrid')) LIKE :pattern)
                """.formatted(scopeColumn);
        long totalItems = jdbc.queryForObject("""
                SELECT count(*)
                FROM cluster_configuration_activity a
                LEFT JOIN users u ON u.id=a.actor_id
                """ + where, parameters, Long.class);
        int totalPages = totalItems == 0 ? 0 : (int) Math.ceil((double) totalItems / size);
        int page = totalPages == 0 ? 0 : Math.max(0, Math.min(requestedPage, totalPages - 1));
        parameters.addValue("limit", size).addValue("offset", page * size);
        List<Activity> items = jdbc.query("""
                SELECT a.id,a.activity_type,a.description,a.created_at,
                       COALESCE(u.display_name,u.email,'PulseGrid') actor
                FROM cluster_configuration_activity a
                LEFT JOIN users u ON u.id=a.actor_id
                """ + where + " ORDER BY a.created_at DESC,a.id DESC LIMIT :limit OFFSET :offset",
                parameters, (rs, row) -> new Activity(rs.getObject("id", UUID.class),
                        rs.getString("activity_type"), rs.getString("description"), rs.getString("actor"),
                        instant(rs.getTimestamp("created_at"))));
        return new ActivityPage(items, page, size, totalItems, totalPages, query);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    public record Activity(UUID activityId, String type, String description, String actor, Instant createdAt) {}
    public record ActivityPage(List<Activity> items, int page, int size, long totalItems, int totalPages,
                               String query) {}
}
