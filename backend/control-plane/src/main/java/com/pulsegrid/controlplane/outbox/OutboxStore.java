package com.pulsegrid.controlplane.outbox;

import com.pulsegrid.common.domain.OutboxStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class OutboxStore {
    private final JdbcTemplate jdbcTemplate;
    private final OutboxProperties properties;
    private final Clock clock;

    public OutboxStore(JdbcTemplate jdbcTemplate, OutboxProperties properties, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public List<OutboxMessage> claimDueBatch() {
        Instant claimedUntil = clock.instant().plus(properties.getClaimDuration());
        return jdbcTemplate.query("""
                WITH candidates AS (
                    SELECT id
                    FROM outbox_events
                    WHERE status IN ('PENDING', 'FAILED')
                      AND available_at <= now()
                    ORDER BY created_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                )
                UPDATE outbox_events AS outbox
                SET available_at = ?
                FROM candidates
                WHERE outbox.id = candidates.id
                RETURNING outbox.id, outbox.aggregate_id, outbox.event_type, outbox.topic,
                          outbox.payload::text, outbox.publish_attempts
                """,
                (resultSet, rowNumber) -> new OutboxMessage(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("aggregate_id", UUID.class),
                        resultSet.getString("event_type"),
                        resultSet.getString("topic"),
                        resultSet.getString("payload"),
                        resultSet.getInt("publish_attempts")
                ),
                properties.getBatchSize(),
                Timestamp.from(claimedUntil)
        );
    }

    public void markPublished(UUID id) {
        jdbcTemplate.update("""
                UPDATE outbox_events
                SET status = 'PUBLISHED',
                    published_at = now(),
                    publish_attempts = publish_attempts + 1,
                    last_error = NULL
                WHERE id = ?
                  AND status IN ('PENDING', 'FAILED')
                """, id);
    }

    public void markPublishFailed(UUID id, int priorAttempts, String error) {
        int failedAttempt = priorAttempts + 1;
        boolean exhausted = failedAttempt >= properties.getMaxPublishAttempts();
        Instant availableAt = clock.instant().plus(retryDelay(failedAttempt));

        jdbcTemplate.update("""
                UPDATE outbox_events
                SET status = ?,
                    publish_attempts = publish_attempts + 1,
                    available_at = ?,
                    last_error = ?
                WHERE id = ?
                  AND status IN ('PENDING', 'FAILED')
                """,
                exhausted ? OutboxStatus.DEAD_LETTER.name() : OutboxStatus.FAILED.name(),
                Timestamp.from(availableAt),
                truncate(error),
                id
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
