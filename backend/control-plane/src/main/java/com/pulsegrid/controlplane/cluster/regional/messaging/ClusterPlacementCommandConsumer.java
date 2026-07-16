package com.pulsegrid.controlplane.cluster.regional.messaging;

import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.AttemptCancelledEvent;
import com.pulsegrid.common.events.AttemptCompletedEvent;
import com.pulsegrid.common.events.AttemptFailedEvent;
import com.pulsegrid.common.events.AttemptStartedEvent;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.QueueNames;
import com.pulsegrid.common.messaging.StrictMessageDecoder;
import com.pulsegrid.common.messaging.commands.CancelClusterAttemptCommand;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.regional.AttemptLifecycleResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalCancellationResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalClusterManager;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component
public class ClusterPlacementCommandConsumer {
    private static final Logger log = LoggerFactory.getLogger(ClusterPlacementCommandConsumer.class);

    private final StrictMessageDecoder decoder;

    private final RegionalClusterManager regionalClusterManager;

    public ClusterPlacementCommandConsumer(ObjectMapper objectMapper, RegionalClusterManager regionalClusterManager) {
        this.decoder = new StrictMessageDecoder(objectMapper);
        this.regionalClusterManager = regionalClusterManager;
    }

    @JmsListener(destination = QueueNames.CLUSTER_EU, containerFactory = "jmsListenerContainerFactory")
    public void consumeEu(String message) throws Exception {
        consume(message);
    }

    @JmsListener(destination = QueueNames.CLUSTER_AM, containerFactory = "jmsListenerContainerFactory")
    public void consumeAm(String message) throws Exception {
        consume(message);
    }

    public void consume(String message) throws Exception {
        String messageType = decoder.declaredType(message, "regional-cluster-queue", java.util.Set.of(
                MessageTypes.PLACE_ATTEMPT,
                MessageTypes.CANCEL_CLUSTER_ATTEMPT,
                MessageTypes.ATTEMPT_STARTED,
                MessageTypes.ATTEMPT_COMPLETED,
                MessageTypes.ATTEMPT_FAILED,
                MessageTypes.ATTEMPT_CANCELLED
        ));
        switch (messageType) {
            case MessageTypes.PLACE_ATTEMPT -> consumePlaceAttempt(message);
            case MessageTypes.CANCEL_CLUSTER_ATTEMPT -> consumeCancelAttempt(message);
            case MessageTypes.ATTEMPT_STARTED -> consumeAttemptStarted(message);
            case MessageTypes.ATTEMPT_COMPLETED -> consumeAttemptCompleted(message);
            case MessageTypes.ATTEMPT_FAILED -> consumeAttemptFailed(message);
            case MessageTypes.ATTEMPT_CANCELLED -> consumeAttemptCancelled(message);
            default -> throw new IllegalStateException("Decoder returned unsupported regional type: " + messageType);
        }
    }

    private void consumePlaceAttempt(String message) throws Exception {
        EventEnvelope<PlaceAttemptCommand> envelope = read(message, MessageTypes.PLACE_ATTEMPT, PlaceAttemptCommand.class);
        RegionalPlacementResult result = regionalClusterManager.handlePlaceAttempt(envelope.payload());
        log.debug("Processed cluster placement command {} with result {}.", envelope.eventId(), result);
    }

    private void consumeCancelAttempt(String message) throws Exception {
        EventEnvelope<CancelClusterAttemptCommand> envelope = read(
                message, MessageTypes.CANCEL_CLUSTER_ATTEMPT, CancelClusterAttemptCommand.class);
        RegionalCancellationResult result = regionalClusterManager.handleCancelAttempt(envelope.payload());
        log.debug("Processed cluster cancellation command {} with result {}.", envelope.eventId(), result);
    }

    private void consumeAttemptStarted(String message) throws Exception {
        EventEnvelope<AttemptStartedEvent> envelope = read(
                message, MessageTypes.ATTEMPT_STARTED, AttemptStartedEvent.class);
        AttemptLifecycleResult result = regionalClusterManager.handleAttemptStarted(envelope.payload());
        log.debug("Processed attempt.started {} with result {}.", envelope.eventId(), result);
    }

    private void consumeAttemptCompleted(String message) throws Exception {
        EventEnvelope<AttemptCompletedEvent> envelope = read(
                message, MessageTypes.ATTEMPT_COMPLETED, AttemptCompletedEvent.class);
        AttemptLifecycleResult result = regionalClusterManager.handleAttemptCompleted(envelope.payload());
        log.debug("Processed attempt.completed {} with result {}.", envelope.eventId(), result);
    }

    private void consumeAttemptFailed(String message) throws Exception {
        EventEnvelope<AttemptFailedEvent> envelope = read(
                message, MessageTypes.ATTEMPT_FAILED, AttemptFailedEvent.class);
        AttemptLifecycleResult result = regionalClusterManager.handleAttemptFailed(envelope.payload());
        log.debug("Processed attempt.failed {} with result {}.", envelope.eventId(), result);
    }

    private void consumeAttemptCancelled(String message) throws Exception {
        EventEnvelope<AttemptCancelledEvent> envelope = read(
                message, MessageTypes.ATTEMPT_CANCELLED, AttemptCancelledEvent.class);
        AttemptLifecycleResult result = regionalClusterManager.handleAttemptCancelled(envelope.payload());
        log.debug("Processed attempt.cancelled {} with result {}.", envelope.eventId(), result);
    }

    private <T> EventEnvelope<T> read(String message, String messageType, Class<T> payloadType) {
        return decoder.decode(message, "regional-cluster-queue", messageType, payloadType);
    }
}
