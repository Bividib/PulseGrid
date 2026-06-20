package com.pulsegrid.controlplane.outbox;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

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

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final OutboxProperties properties = properties();
    private final OutboxStore store = new OutboxStore(
            jdbcTemplate,
            properties,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void failedPublishBecomesRetryableWithExponentialBackoff() {
        UUID id = UUID.randomUUID();

        store.markPublishFailed(id, 1, "connection refused");

        Object[] arguments = capturedUpdateArguments();
        assertThat(arguments[0]).isEqualTo("FAILED");
        assertThat(arguments[1]).isEqualTo(Timestamp.from(NOW.plusSeconds(4)));
        assertThat(arguments[2]).isEqualTo("connection refused");
        assertThat(arguments[3]).isEqualTo(id);
    }

    @Test
    void exhaustedPublishMovesToApplicationDeadLetterState() {
        UUID id = UUID.randomUUID();

        store.markPublishFailed(id, 2, "still unavailable");

        Object[] arguments = capturedUpdateArguments();
        assertThat(arguments[0]).isEqualTo("DEAD_LETTER");
        assertThat(arguments[3]).isEqualTo(id);
    }

    @Test
    void retryDelayIsCapped() {
        properties.setMaxPublishAttempts(20);
        UUID id = UUID.randomUUID();

        store.markPublishFailed(id, 10, "long outage");

        Object[] arguments = capturedUpdateArguments();
        assertThat(arguments[1]).isEqualTo(Timestamp.from(NOW.plusSeconds(10)));
    }

    @Test
    void longBrokerErrorsAreBoundedBeforePersistence() {
        store.markPublishFailed(UUID.randomUUID(), 0, "x".repeat(2500));

        Object[] arguments = capturedUpdateArguments();
        assertThat((String) arguments[2]).hasSize(2000);
    }

    private Object[] capturedUpdateArguments() {
        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(anyString(), captor.capture());
        return captor.getValue();
    }

    private OutboxProperties properties() {
        OutboxProperties value = new OutboxProperties();
        value.setMaxPublishAttempts(3);
        value.setRetryBaseDelay(Duration.ofSeconds(2));
        value.setRetryMaxDelay(Duration.ofSeconds(10));
        return value;
    }
}
