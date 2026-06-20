package com.pulsegrid.controlplane.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.controlplane.cluster.regional.RegionalClusterManager;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class WorkerHeartbeatConsumer {
    private final ObjectMapper objectMapper;
    private final RegionalClusterManager regionalClusterManager;

    public WorkerHeartbeatConsumer(ObjectMapper objectMapper, RegionalClusterManager regionalClusterManager) {
        this.objectMapper = objectMapper;
        this.regionalClusterManager = regionalClusterManager;
    }

    @JmsListener(destination = "q.pulsegrid.metrics", containerFactory = "jmsListenerContainerFactory")
    public void consume(String message) throws Exception {
        var envelopeType = objectMapper.getTypeFactory()
                .constructParametricType(EventEnvelope.class, WorkerHeartbeatEvent.class);
        EventEnvelope<WorkerHeartbeatEvent> envelope = objectMapper.readValue(message, envelopeType);
        envelope.requireType(MessageTypes.WORKER_HEARTBEAT);
        regionalClusterManager.handleHeartbeat(envelope.payload());
    }
}

