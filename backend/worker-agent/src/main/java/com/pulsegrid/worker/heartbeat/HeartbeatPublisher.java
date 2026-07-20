package com.pulsegrid.worker.heartbeat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.worker.config.WorkerProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Component
@ConditionalOnProperty(name = "pulsegrid.messaging.jms-enabled", havingValue = "true")
public class HeartbeatPublisher {
    private final WorkerProperties properties;
    private final ObjectMapper objectMapper;
    private final JmsTemplate jmsTemplate;
    private final Clock clock;
    private final UUID workerSessionId = UUID.randomUUID();
    private final AtomicLong sequence = new AtomicLong();

    public HeartbeatPublisher(
            WorkerProperties properties,
            ObjectMapper objectMapper,
            @Qualifier("heartbeatJmsTemplate") JmsTemplate jmsTemplate,
            Clock clock
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.jmsTemplate = jmsTemplate;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.worker.heartbeat-interval-ms:2000}")
    public void publishHeartbeat() throws Exception {
        WorkerHeartbeatEvent heartbeat = new WorkerHeartbeatEvent(
                properties.id(),
                workerSessionId,
                properties.name(),
                properties.region(),
                sequence.incrementAndGet(),
                WorkerStatus.HEALTHY.name(),
                properties.cpu(),
                properties.memoryMb(),
                properties.vramMb(),
                properties.cpu(),
                properties.memoryMb(),
                properties.vramMb(),
                null,
                properties.tags(),
                clock.instant()
        );
        EventEnvelope<WorkerHeartbeatEvent> envelope = EventEnvelope.of(
                MessageTypes.WORKER_HEARTBEAT,
                workerCorrelationId(),
                heartbeat
        );

        jmsTemplate.convertAndSend(
                TopicNames.workerHeartbeat(properties.region(), properties.name()),
                objectMapper.writeValueAsString(envelope),
                message -> {
                    message.setJMSCorrelationID(envelope.correlationId().toString());
                    message.setStringProperty("pulsegrid_message_id", envelope.eventId().toString());
                    message.setStringProperty("pulsegrid_correlation_id", envelope.correlationId().toString());
                    message.setStringProperty("pulsegrid_message_type", envelope.eventType());
                    message.setStringProperty("pulsegrid_message_version", envelope.version());
                    return message;
                }
        );
    }

    private UUID workerCorrelationId() {
        return properties.id();
    }
}

