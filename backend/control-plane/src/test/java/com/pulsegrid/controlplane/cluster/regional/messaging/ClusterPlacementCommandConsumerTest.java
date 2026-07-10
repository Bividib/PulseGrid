package com.pulsegrid.controlplane.cluster.regional.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.regional.RegionalClusterManager;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClusterPlacementCommandConsumerTest {
    private static final UUID EVENT_ID = UUID.fromString("60000000-0000-0000-0000-000000000001");
    private static final UUID JOB_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID ATTEMPT_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID WORKER_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final RegionalClusterManager manager = mock(RegionalClusterManager.class);
    private final ClusterPlacementCommandConsumer consumer = new ClusterPlacementCommandConsumer(objectMapper, manager);

    @Test
    void doesNotAcknowledgeTransientSkippedPlacement() throws Exception {
        when(manager.handlePlaceAttempt(any())).thenReturn(RegionalPlacementResult.skipped(
                RegionalPlacementStatus.NO_ELIGIBLE_WORKER,
                JOB_ID,
                ATTEMPT_ID,
                null,
                "No worker available."
        ));

        assertThatThrownBy(() -> consumer.consume(message()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("was not assigned");
    }

    @Test
    void acknowledgesIdempotentAlreadyAssignedResult() throws Exception {
        when(manager.handlePlaceAttempt(any())).thenReturn(RegionalPlacementResult.skipped(
                RegionalPlacementStatus.ALREADY_ASSIGNED,
                JOB_ID,
                ATTEMPT_ID,
                WORKER_ID,
                "Already assigned."
        ));

        assertThatCode(() -> consumer.consume(message())).doesNotThrowAnyException();
    }

    private String message() throws Exception {
        return objectMapper.writeValueAsString(new EventEnvelope<>(
                EVENT_ID,
                MessageTypes.PLACE_ATTEMPT,
                "v1",
                JOB_ID,
                Instant.parse("2026-06-20T12:00:00Z"),
                command()
        ));
    }

    private PlaceAttemptCommand command() {
        return new PlaceAttemptCommand(
                JOB_ID,
                ATTEMPT_ID,
                1,
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "eu",
                "alpine:latest",
                "echo hello",
                Map.of("MODE", "test"),
                1,
                512,
                null,
                60,
                Map.of("tier", "small")
        );
    }
}
