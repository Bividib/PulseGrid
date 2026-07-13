package com.pulsegrid.controlplane.outbox;

import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class OutboxStoreTest {
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final OutboxProperties properties = properties();
    private final OutboxStore store = new OutboxStore(
            jdbcTemplate,
            new SqlLoader(new DefaultResourceLoader()),
            properties,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void failedPublishBecomesRetryableWithExponentialBackoff() {
        UUID id = UUID.randomUUID();

        store.markPublishFailed(id, 1, "connection refused");

        MapSqlParameterSource arguments = capturedUpdateArguments();
        assertThat(arguments.getValue("status")).isEqualTo("FAILED");
        assertThat(arguments.getValue("availableAt")).isEqualTo(Timestamp.from(NOW.plusSeconds(4)));
        assertThat(arguments.getValue("lastError")).isEqualTo("connection refused");
        assertThat(arguments.getValue("id")).isEqualTo(id);
    }

    @Test
    void exhaustedPublishMovesToApplicationDeadLetterState() {
        UUID id = UUID.randomUUID();

        store.markPublishFailed(id, 2, "still unavailable");

        MapSqlParameterSource arguments = capturedUpdateArguments();
        assertThat(arguments.getValue("status")).isEqualTo("DEAD_LETTER");
        assertThat(arguments.getValue("id")).isEqualTo(id);
    }

    @Test
    void retryDelayIsCapped() {
        properties.setMaxPublishAttempts(20);
        UUID id = UUID.randomUUID();

        store.markPublishFailed(id, 10, "long outage");

        MapSqlParameterSource arguments = capturedUpdateArguments();
        assertThat(arguments.getValue("availableAt")).isEqualTo(Timestamp.from(NOW.plusSeconds(10)));
    }

    @Test
    void longBrokerErrorsAreBoundedBeforePersistence() {
        store.markPublishFailed(UUID.randomUUID(), 0, "x".repeat(2500));

        MapSqlParameterSource arguments = capturedUpdateArguments();
        assertThat((String) arguments.getValue("lastError")).hasSize(2000);
    }

    private MapSqlParameterSource capturedUpdateArguments() {
        ArgumentCaptor<SqlParameterSource> captor = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate).update(anyString(), captor.capture());
        return (MapSqlParameterSource) captor.getValue();
    }

    private OutboxProperties properties() {
        OutboxProperties value = new OutboxProperties();
        value.setMaxPublishAttempts(3);
        value.setRetryBaseDelay(Duration.ofSeconds(2));
        value.setRetryMaxDelay(Duration.ofSeconds(10));
        return value;
    }
}
