package com.pulsegrid.controlplane.cluster.regional.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.AttemptCompletedEvent;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.regional.AttemptLifecycleResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalClusterManager;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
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
    void acknowledgesSkippedPlacementAfterDurableStateTransition() throws Exception {
        when(manager.handlePlaceAttempt(any())).thenReturn(RegionalPlacementResult.skipped(
                RegionalPlacementStatus.NO_ELIGIBLE_WORKER,
                JOB_ID,
                ATTEMPT_ID,
                null,
                "No worker available."
        ));

        assertThatCode(() -> consumer.consume(message())).doesNotThrowAnyException();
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

    @Test
    void dispatchesAttemptCompletedLifecycleEvent() throws Exception {
        AttemptCompletedEvent event = completedEvent();
        when(manager.handleAttemptCompleted(event))
                .thenReturn(AttemptLifecycleResult.recorded(JOB_ID, ATTEMPT_ID, "done"));

        consumer.consume(envelope(MessageTypes.ATTEMPT_COMPLETED, event));

        verify(manager).handleAttemptCompleted(event);
    }

    private String message() throws Exception {
        return envelope(MessageTypes.PLACE_ATTEMPT, command());
    }

    private String envelope(String type, Object payload) throws Exception {
        return objectMapper.writeValueAsString(new EventEnvelope<>(
                EVENT_ID,
                type,
                "v1",
                JOB_ID,
                Instant.parse("2026-06-20T12:00:00Z"),
                payload
        ));
    }

    private AttemptCompletedEvent completedEvent() {
        return new AttemptCompletedEvent(
                JOB_ID,
                ATTEMPT_ID,
                1,
                WORKER_ID,
                "worker-eu-a",
                "eu",
                1,
                "fence-1",
                0,
                "stdout.log",
                "stderr.log",
                "artifact-dir",
                Instant.parse("2026-06-20T12:00:10Z")
        );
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
