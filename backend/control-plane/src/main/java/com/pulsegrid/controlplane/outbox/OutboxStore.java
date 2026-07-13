package com.pulsegrid.controlplane.outbox;

import com.pulsegrid.common.domain.OutboxStatus;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class OutboxStore implements OutboxMessageStore {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final SqlLoader sqlLoader;
    private final OutboxProperties properties;
    private final Clock clock;

    public OutboxStore(
            NamedParameterJdbcTemplate jdbcTemplate,
            SqlLoader sqlLoader,
            OutboxProperties properties,
            Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.sqlLoader = sqlLoader;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    @Override
    public List<OutboxMessage> claimDueBatch() {
        Instant claimedUntil = clock.instant().plus(properties.getClaimDuration());
        return jdbcTemplate.query(
                sqlLoader.load("outbox/claim-due-batch.sql"),
                new MapSqlParameterSource()
                        .addValue("batchSize", properties.getBatchSize())
                        .addValue("claimedUntil", Timestamp.from(claimedUntil)),
                (resultSet, rowNumber) -> new OutboxMessage(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("aggregate_id", UUID.class),
                        resultSet.getString("event_type"),
                        resultSet.getString("topic"),
                        resultSet.getString("payload"),
                        resultSet.getInt("publish_attempts")
                )
        );
    }

    @Override
    public void markPublished(UUID id) {
        jdbcTemplate.update(
                sqlLoader.load("outbox/mark-published.sql"),
                new MapSqlParameterSource("id", id)
        );
    }

    @Override
    public void markPublishFailed(UUID id, int priorAttempts, String error) {
        int failedAttempt = priorAttempts + 1;
        boolean exhausted = failedAttempt >= properties.getMaxPublishAttempts();
        Instant availableAt = clock.instant().plus(retryDelay(failedAttempt));

        jdbcTemplate.update(
                sqlLoader.load("outbox/mark-publish-failed.sql"),
                new MapSqlParameterSource()
                        .addValue("status", exhausted ? OutboxStatus.DEAD_LETTER.name() : OutboxStatus.FAILED.name())
                        .addValue("availableAt", Timestamp.from(availableAt))
                        .addValue("lastError", truncate(error))
                        .addValue("id", id)
        );
    }

    private java.time.Duration retryDelay(int failedAttempt) {
        long exponent = Math.min(failedAttempt - 1L, 30L);
        long multiplier = 1L << exponent;
        java.time.Duration requested;
        try {
            requested = properties.getRetryBaseDelay().multipliedBy(multiplier);
        } catch (ArithmeticException ex) {
            return properties.getRetryMaxDelay();
        }
        return requested.compareTo(properties.getRetryMaxDelay()) > 0
                ? properties.getRetryMaxDelay()
                : requested;
    }

    private String truncate(String error) {
        String value = error == null || error.isBlank() ? "Unknown broker publish failure" : error;
        return value.length() <= 2000 ? value : value.substring(0, 2000);
    }
}
