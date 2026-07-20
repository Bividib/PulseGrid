package com.pulsegrid.controlplane.operational;

import com.pulsegrid.controlplane.api.BadRequestException;
import com.pulsegrid.controlplane.api.OperationalQueryController.ActivityItem;
import com.pulsegrid.controlplane.api.OperationalQueryController.SearchItem;
import com.pulsegrid.controlplane.api.OperationalQueryController.SearchResults;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.projection.PublicPayloadSanitizer;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class OperationalQueryService {
    private final NamedParameterJdbcTemplate jdbc;
    private final JsonbMapper jsonb;
    private final PublicPayloadSanitizer payloadSanitizer;
    private final Clock clock;

    public OperationalQueryService(NamedParameterJdbcTemplate jdbc, JsonbMapper jsonb,
            PublicPayloadSanitizer payloadSanitizer, Clock clock) {
        this.jdbc = jdbc;
        this.jsonb = jsonb;
        this.payloadSanitizer = payloadSanitizer;
        this.clock = clock;
    }

    public DashboardSummary dashboardSummary(UUID userId) {
        long[] jobs = jdbc.queryForObject("""
                SELECT count(*),
                       count(*) FILTER (WHERE j.status IN ('CREATED','QUEUED','ROUTED','SCHEDULED','STARTING','RUNNING','RETRYING','CANCEL_REQUESTED')),
                       count(*) FILTER (WHERE j.status IN ('CREATED','QUEUED','RETRYING')),
                       count(*) FILTER (WHERE j.status IN ('SUCCEEDED','FAILED','CANCELLED','TIMED_OUT','DEAD_LETTER'))
                FROM jobs j JOIN job_submissions s ON s.id=j.submission_id
                WHERE s.user_id=:userId
                """, new MapSqlParameterSource("userId", userId), (rs, row) -> new long[] {
                        rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)
                });
        long[] clusters = jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE status='HEALTHY'), count(*) FROM clusters
                """, new MapSqlParameterSource(), (rs, row) -> new long[] { rs.getLong(1), rs.getLong(2) });
        long[] workers = jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE status='HEALTHY' AND last_seen_at >= now() - interval '30 seconds'), count(*)
                FROM workers
                """, new MapSqlParameterSource(), (rs, row) -> new long[] { rs.getLong(1), rs.getLong(2) });
        return new DashboardSummary(
                jobs[0], jobs[1], jobs[2], jobs[3],
                clusters[0], clusters[1], workers[0], workers[1], clock.instant());
    }

    public SearchResults search(UUID userId, String query, int limit) {
        String term = query == null ? "" : query.trim();
        if (term.length() < 2) throw new BadRequestException("Search requires at least two characters.");
        int capped = Math.min(Math.max(limit, 1), 20);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("q", "%" + escape(term.toLowerCase(Locale.ROOT)) + "%")
                .addValue("limit", capped);
        List<SearchItem> jobs = jdbc.query("""
                SELECT j.id,s.name FROM jobs j JOIN job_submissions s ON s.id=j.submission_id
                WHERE s.user_id=:userId AND lower(s.name) LIKE :q ESCAPE '\\'
                ORDER BY j.created_at DESC,j.id DESC LIMIT :limit
                """, parameters, (rs, row) -> new SearchItem(rs.getObject(1, UUID.class), rs.getString(2), "job"));
        List<SearchItem> clusters = jdbc.query("""
                SELECT id,name FROM clusters WHERE lower(name) LIKE :q ESCAPE '\\' OR lower(region) LIKE :q ESCAPE '\\'
                ORDER BY name,id LIMIT :limit
                """, parameters, (rs, row) -> new SearchItem(rs.getObject(1, UUID.class), rs.getString(2), "cluster"));
        List<SearchItem> workers = jdbc.query("""
                SELECT id,name FROM workers WHERE lower(name) LIKE :q ESCAPE '\\' ORDER BY name,id LIMIT :limit
                """, parameters, (rs, row) -> new SearchItem(rs.getObject(1, UUID.class), rs.getString(2), "worker"));
        return new SearchResults(jobs, clusters, workers);
    }

    public List<ActivityItem> activity(UUID userId, int limit) {
        int capped = Math.min(Math.max(limit, 1), 50);
        return jdbc.query("""
                SELECT e.id,e.job_id,e.job_attempt_id,e.event_type,e.payload::text,e.created_at,s.name
                FROM job_events e JOIN jobs j ON j.id=e.job_id JOIN job_submissions s ON s.id=j.submission_id
                WHERE s.user_id=:userId ORDER BY e.created_at DESC,e.id DESC LIMIT :limit
                """, new MapSqlParameterSource().addValue("userId", userId).addValue("limit", capped),
                (rs, row) -> new ActivityItem(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getString(7),
                        payloadSanitizer.sanitize(jsonb.readMap(rs.getString(5))), instant(rs.getTimestamp(6))));
    }

    private String escape(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
