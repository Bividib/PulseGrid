package com.pulsegrid.controlplane.projection;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.controlplane.realtime.RealtimeWebSocketHandler;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JobEventRealtimePublisherTest {
    private final JobEventProjectionRepository repository = mock(JobEventProjectionRepository.class);
    private final RealtimeWebSocketHandler webSocketHandler = mock(RealtimeWebSocketHandler.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final PulseGridTransitionMetrics metrics = mock(PulseGridTransitionMetrics.class);
    private final JobEventRealtimePublisher publisher = new JobEventRealtimePublisher(
            repository,
            new UiProjectionService(new PublicPayloadSanitizer()),
            webSocketHandler,
            objectMapper,
            Clock.fixed(Instant.parse("2026-06-20T12:01:00Z"), ZoneOffset.UTC),
            metrics
    );

    @Test
    void firstPollInitializesCursorWithoutBroadcastingHistoricalEvents() {
        JobEventCursor cursor = new JobEventCursor(
                UUID.fromString("90000000-0000-0000-0000-000000000001"),
                Instant.parse("2026-06-20T12:00:00Z")
        );
        when(repository.latestCursor()).thenReturn(Optional.of(cursor));

        publisher.publishNewEvents();

        verify(repository).latestCursor();
        verify(repository, never()).findAfter(any(), eq(100));
        verify(webSocketHandler, never()).sendToUser(any(), any());
    }

    @Test
    void laterPollBroadcastsNewUiEventsAndAdvancesCursor() throws Exception {
        JobEventCursor cursor = new JobEventCursor(
                UUID.fromString("90000000-0000-0000-0000-000000000001"),
                Instant.parse("2026-06-20T12:00:00Z")
        );
        JobEventProjectionRow row = new JobEventProjectionRow(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("90000000-0000-0000-0000-000000000002"),
                "attempt.completed",
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("40000000-0000-0000-0000-000000000001"),
                "SUCCEEDED",
                "SUCCEEDED",
                "demo-job",
                Map.of("exitCode", 0, "fencingToken", "secret"),
                Instant.parse("2026-06-20T12:00:05Z")
        );
        when(repository.latestCursor()).thenReturn(Optional.of(cursor));
        when(repository.findAfter(cursor, 100)).thenReturn(List.of(row));
        when(repository.findAfter(row.cursor(), 100)).thenReturn(List.of());

        publisher.publishNewEvents();
        publisher.publishNewEvents();
        publisher.publishNewEvents();

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(webSocketHandler).sendToUser(eq(row.ownerId()), payload.capture());
        JsonNode json = objectMapper.readTree(payload.getValue());
        assertThat(json.get("kind").asText()).isEqualTo("job-event");
        assertThat(json.get("eventType").asText()).isEqualTo("attempt.completed");
        assertThat(json.get("jobStatus").asText()).isEqualTo("SUCCEEDED");
        assertThat(json.get("payload").has("exitCode")).isTrue();
        assertThat(json.get("payload").has("fencingToken")).isFalse();
        verify(repository).findAfter(row.cursor(), 100);
    }

    @Test
    void doesNotAdvanceCursorWhenBroadcastFails() {
        JobEventCursor cursor = new JobEventCursor(
                UUID.fromString("90000000-0000-0000-0000-000000000001"),
                Instant.parse("2026-06-20T12:00:00Z")
        );
        JobEventProjectionRow row = new JobEventProjectionRow(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("90000000-0000-0000-0000-000000000002"),
                "attempt.failed",
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("40000000-0000-0000-0000-000000000001"),
                "RETRYING",
                "FAILED",
                "demo-job",
                Map.of("failureReason", "boom"),
                Instant.parse("2026-06-20T12:00:05Z")
        );
        when(repository.latestCursor()).thenReturn(Optional.of(cursor));
        when(repository.findAfter(cursor, 100)).thenReturn(List.of(row));
        org.mockito.Mockito.doThrow(new IllegalStateException("websocket unavailable"))
                .when(webSocketHandler)
                .sendToUser(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());

        publisher.publishNewEvents();
        publisher.publishNewEvents();
        publisher.publishNewEvents();

        verify(repository, times(2)).findAfter(cursor, 100);
        verify(repository, never()).findAfter(row.cursor(), 100);
    }
}
