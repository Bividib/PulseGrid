package com.pulsegrid.controlplane.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.controlplane.cluster.regional.RegionalClusterManager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class WorkerHeartbeatConsumerTest {
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final RegionalClusterManager clusterManager = mock(RegionalClusterManager.class);
    private final WorkerHeartbeatConsumer consumer = new WorkerHeartbeatConsumer(objectMapper, clusterManager);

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
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Expected message type");
        verifyNoInteractions(clusterManager);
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
