package com.pulsegrid.controlplane.projection;

import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcJobEventProjectionRepository implements JobEventProjectionRepository {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;

    public JdbcJobEventProjectionRepository(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
    }

    @Override
    public Optional<JobEventCursor> latestCursor() {
        return jdbcTemplate.query(
                sqlLoader.load("projection/latest-job-event-cursor.sql"),
                new MapSqlParameterSource(),
                (resultSet, rowNumber) -> new JobEventCursor(
                        resultSet.getObject("event_id", UUID.class),
                        instant(resultSet.getTimestamp("created_at"))
                )
        ).stream().findFirst();
    }

    @Override
    public List<JobEventProjectionRow> findAfter(JobEventCursor cursor, int limit) {
        return jdbcTemplate.query(
                sqlLoader.load("projection/find-job-events-after.sql"),
                new MapSqlParameterSource()
                        .addValue("cursorCreatedAt", cursor == null ? null : Timestamp.from(cursor.createdAt()))
                        .addValue("cursorEventId", cursor == null ? null : cursor.eventId())
                        .addValue("limit", limit),
                (resultSet, rowNumber) -> row(resultSet)
        );
    }

    private JobEventProjectionRow row(ResultSet resultSet) throws SQLException {
        return new JobEventProjectionRow(
                resultSet.getObject("owner_id", UUID.class),
                resultSet.getObject("event_id", UUID.class),
                resultSet.getString("event_type"),
                resultSet.getObject("job_id", UUID.class),
                resultSet.getObject("attempt_id", UUID.class),
                resultSet.getString("job_status"),
                resultSet.getString("attempt_status"),
                resultSet.getString("job_name"),
                jsonbMapper.readMap(resultSet.getString("payload")),
                instant(resultSet.getTimestamp("created_at"))
        );
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
