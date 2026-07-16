package com.pulsegrid.controlplane.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.controlplane.cluster.regional.RegionalClusterManager;
import org.junit.jupiter.api.Test;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class WorkerHeartbeatConsumerTest {
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final RegionalClusterManager clusterManager = mock(RegionalClusterManager.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final WorkerHeartbeatConsumer consumer = new WorkerHeartbeatConsumer(
            objectMapper, clusterManager, meterRegistry);

    @Test
    void validatedEnvelopeDispatchesTypedHeartbeat() throws Exception {
        WorkerHeartbeatEvent heartbeat = heartbeat();
        EventEnvelope<WorkerHeartbeatEvent> envelope = EventEnvelope.of(
                MessageTypes.WORKER_HEARTBEAT,
                UUID.randomUUID(),
                heartbeat
        );

        consumer.consume(objectMapper.writeValueAsString(envelope));

        verify(clusterManager).handleHeartbeat(heartbeat);
    }

    @Test
    void unexpectedMessageTypeIsRejectedBeforeDomainDispatch() throws Exception {
        EventEnvelope<WorkerHeartbeatEvent> envelope = EventEnvelope.of(
                MessageTypes.JOB_QUEUED,
                UUID.randomUUID(),
                heartbeat()
        );
        String json = objectMapper.writeValueAsString(envelope);

        assertThatThrownBy(() -> consumer.consume(json))
                .isInstanceOf(com.pulsegrid.common.messaging.MessageDecodingException.class)
                .extracting(exception -> ((com.pulsegrid.common.messaging.MessageDecodingException) exception).failure())
                .isEqualTo(com.pulsegrid.common.messaging.MessageDecodeFailure.UNSUPPORTED_TYPE);
        verifyNoInteractions(clusterManager);
    }

    @Test
    void historicalBareHeartbeatIsDiscardedWithoutRegistryDispatch() throws Exception {
        consumer.consume(fixture("legacy-worker-heartbeat-pre-a17e298.json"));

        verifyNoInteractions(clusterManager);
        assertThat(meterRegistry.counter("pulsegrid.messaging.legacy_heartbeat.discarded").count())
                .isEqualTo(1.0);
    }

    @Test
    void currentFixtureDispatchesToRegistry() throws Exception {
        consumer.consume(fixture("current-worker-heartbeat-envelope.json"));

        verify(clusterManager).handleHeartbeat(org.mockito.ArgumentMatchers.any(WorkerHeartbeatEvent.class));
    }

    @Test
    void malformedJsonIsClassifiedWithoutDispatch() {
        assertFailure("{not-json", com.pulsegrid.common.messaging.MessageDecodeFailure.MALFORMED_JSON);
    }

    @Test
    void missingEventIdIsClassifiedWithoutDispatch() throws Exception {
        String json = fixture("current-worker-heartbeat-envelope.json")
                .replace("\"eventId\": \"60000000-0000-0000-0000-000000000001\",", "");

        assertFailure(json, com.pulsegrid.common.messaging.MessageDecodeFailure.MISSING_ENVELOPE_FIELDS);
    }

    @Test
    void unsupportedVersionIsClassifiedWithoutDispatch() throws Exception {
        String json = fixture("current-worker-heartbeat-envelope.json")
                .replace("\"version\": \"v1\"", "\"version\": \"v2\"");

        assertFailure(json, com.pulsegrid.common.messaging.MessageDecodeFailure.UNSUPPORTED_VERSION);
    }

    @Test
    void invalidTypedPayloadIsClassifiedWithoutDispatch() throws Exception {
        String json = fixture("current-worker-heartbeat-envelope.json")
                .replace("\"workerId\": \"20000000-0000-0000-0000-000000000001\"",
                        "\"workerId\": \"not-a-uuid\"");

        assertFailure(json, com.pulsegrid.common.messaging.MessageDecodeFailure.INVALID_TYPED_PAYLOAD);
    }

    private void assertFailure(String json, com.pulsegrid.common.messaging.MessageDecodeFailure failure) {
        assertThatThrownBy(() -> consumer.consume(json))
                .isInstanceOf(com.pulsegrid.common.messaging.MessageDecodingException.class)
                .extracting(exception -> ((com.pulsegrid.common.messaging.MessageDecodingException) exception).failure())
                .isEqualTo(failure);
        verifyNoInteractions(clusterManager);
    }

    private String fixture(String name) throws Exception {
        try (var stream = getClass().getResourceAsStream("/fixtures/messaging/" + name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing fixture: " + name);
            }
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private WorkerHeartbeatEvent heartbeat() {
        return new WorkerHeartbeatEvent(
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                1,
                "HEALTHY",
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                Map.of("tier", "small"),
                Instant.parse("2026-06-20T12:00:00Z")
        );
    }
}
