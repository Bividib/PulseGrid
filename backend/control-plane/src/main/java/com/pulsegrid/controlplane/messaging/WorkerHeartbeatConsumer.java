package com.pulsegrid.controlplane.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.QueueNames;
import com.pulsegrid.common.messaging.StrictMessageDecoder;
import com.pulsegrid.controlplane.cluster.regional.RegionalClusterManager;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class WorkerHeartbeatConsumer {
    private static final Logger log = LoggerFactory.getLogger(WorkerHeartbeatConsumer.class);

    private final StrictMessageDecoder decoder;
    private final RegionalClusterManager regionalClusterManager;
    private final Counter legacyHeartbeatCounter;
    private boolean legacyWarningLogged;

    public WorkerHeartbeatConsumer(
            ObjectMapper objectMapper,
            RegionalClusterManager regionalClusterManager,
            MeterRegistry meterRegistry
    ) {
        this.decoder = new StrictMessageDecoder(objectMapper);
        this.regionalClusterManager = regionalClusterManager;
        this.legacyHeartbeatCounter = Counter.builder("pulsegrid.messaging.legacy_heartbeat.discarded")
                .description("Obsolete pre-envelope heartbeat snapshots discarded from the metrics queue")
                .register(meterRegistry);
    }

    @JmsListener(destination = "q.pulsegrid.metrics", containerFactory = "jmsListenerContainerFactory")
    public void consume(String message) throws Exception {
        if (decoder.isKnownLegacyHeartbeat(message, QueueNames.METRICS)) {
            legacyHeartbeatCounter.increment();
            logLegacyHeartbeatOnce();
            return;
        }
        EventEnvelope<WorkerHeartbeatEvent> envelope = decoder.decode(
                message,
                QueueNames.METRICS,
                MessageTypes.WORKER_HEARTBEAT,
                WorkerHeartbeatEvent.class
        );
        regionalClusterManager.handleHeartbeat(envelope.payload());
    }

    private synchronized void logLegacyHeartbeatOnce() {
        if (legacyWarningLogged) {
            return;
        }
        legacyWarningLogged = true;
        log.warn("Discarding obsolete pre-envelope worker heartbeat snapshots from {}.", QueueNames.METRICS);
    }
}

