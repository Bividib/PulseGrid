package com.pulsegrid.worker.heartbeat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.worker.config.WorkerProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

@Component
@ConditionalOnProperty(name = "pulsegrid.messaging.jms-enabled", havingValue = "true")
public class HeartbeatPublisher {
    private final WorkerProperties properties;
    private final ObjectMapper objectMapper;
    private final JmsTemplate jmsTemplate;
    private final AtomicLong sequence = new AtomicLong();

    public HeartbeatPublisher(
            WorkerProperties properties,
            ObjectMapper objectMapper,
            @Qualifier("topicJmsTemplate") JmsTemplate jmsTemplate
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.jmsTemplate = jmsTemplate;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.worker.heartbeat-interval-ms:2000}")
    public void publishHeartbeat() throws Exception {
        WorkerHeartbeatEvent event = new WorkerHeartbeatEvent(
                properties.id(),
                properties.region(),
                sequence.incrementAndGet(),
                "HEALTHY",
                properties.cpu(),
                properties.memoryMb(),
                properties.vramMb(),
                null,
                properties.tags(),
                Instant.now()
        );

        jmsTemplate.convertAndSend(
                TopicNames.workerHeartbeat(properties.region(), properties.id()),
                objectMapper.writeValueAsString(event)
        );
    }
}

