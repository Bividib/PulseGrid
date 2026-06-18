package com.pulsegrid.worker.heartbeat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.worker.config.WorkerProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class HeartbeatPublisher {
    private final WorkerProperties properties;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<JmsTemplate> jmsTemplateProvider;
    private final AtomicLong sequence = new AtomicLong();

    public HeartbeatPublisher(
            WorkerProperties properties,
            ObjectMapper objectMapper,
            ObjectProvider<JmsTemplate> jmsTemplateProvider
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.jmsTemplateProvider = jmsTemplateProvider;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.worker.heartbeat-interval-ms:2000}")
    public void publishHeartbeat() throws Exception {
        JmsTemplate jmsTemplate = jmsTemplateProvider.getIfAvailable();
        if (jmsTemplate == null) {
            return;
        }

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

