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
    private final WorkerTelemetryCollector telemetry;
    private final UUID workerSessionId = UUID.randomUUID();
    private final Instant sessionStartedAt;
    private final AtomicLong sequence = new AtomicLong();

    public HeartbeatPublisher(
            WorkerProperties properties,
            ObjectMapper objectMapper,
            @Qualifier("heartbeatJmsTemplate") JmsTemplate jmsTemplate,
            Clock clock,
            WorkerTelemetryCollector telemetry
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.jmsTemplate = jmsTemplate;
        this.clock = clock;
        this.telemetry = telemetry;
        this.sessionStartedAt = clock.instant();
    }

    @Scheduled(fixedDelayString = "${pulsegrid.worker.heartbeat-interval-ms:2000}")
    public void publishHeartbeat() throws Exception {
        WorkerTelemetryCollector.Snapshot runtime = telemetry.snapshot();
        int availableCpu = Math.max(0, properties.cpu() - runtime.allocatedCpu());
        int availableMemory = Math.max(0, properties.memoryMb() - runtime.allocatedMemoryMb());
        Integer availableVram = properties.vramMb() == null ? null
                : Math.max(0, properties.vramMb() - runtime.allocatedVramMb());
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
                availableCpu,
                availableMemory,
                availableVram,
                runtime.activeAttempts().isEmpty() ? null : runtime.activeAttempts().getFirst().attemptId().toString(),
                properties.tags(),
                clock.instant(),
                runtime.activeAttempts(),
                runtime.physicalCpuPercent(),
                runtime.physicalMemoryUsedMb(),
                sessionStartedAt,
                runtime.systemInformation()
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

