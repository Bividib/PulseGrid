package com.pulsegrid.controlplane.cluster.regional.messaging;

import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.QueueNames;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.regional.RegionalClusterManager;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementResult;
import com.pulsegrid.controlplane.cluster.regional.RegionalPlacementStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component
public class ClusterPlacementCommandConsumer {
    private static final Logger log = LoggerFactory.getLogger(ClusterPlacementCommandConsumer.class);

    private final ObjectMapper objectMapper;

    private final RegionalClusterManager regionalClusterManager;

    public ClusterPlacementCommandConsumer(ObjectMapper objectMapper, RegionalClusterManager regionalClusterManager) {
        this.objectMapper = objectMapper;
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
        var envelopeType = objectMapper.getTypeFactory()
                .constructParametricType(EventEnvelope.class, PlaceAttemptCommand.class);
        EventEnvelope<PlaceAttemptCommand> envelope = objectMapper.readValue(message, envelopeType);
        envelope.requireType(MessageTypes.PLACE_ATTEMPT);
        RegionalPlacementResult result = regionalClusterManager.handlePlaceAttempt(envelope.payload());
        log.debug("Processed cluster placement command {} with result {}.", envelope.eventId(), result);
        if (shouldRetry(result.status())) {
            throw new IllegalStateException(
                    "Regional placement command " + envelope.eventId() + " was not assigned: " + result
            );
        }
    }

    private boolean shouldRetry(RegionalPlacementStatus status) {
        return status == RegionalPlacementStatus.NO_ELIGIBLE_WORKER
                || status == RegionalPlacementStatus.WORKER_NOT_AVAILABLE
                || status == RegionalPlacementStatus.INSUFFICIENT_CAPACITY;
    }
}
