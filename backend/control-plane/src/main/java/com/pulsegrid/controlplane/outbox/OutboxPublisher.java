package com.pulsegrid.controlplane.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import com.solacesystems.jms.SupportedProperty;

@Service
@ConditionalOnProperty(name = "pulsegrid.outbox.enabled", havingValue = "true")
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxMessageStore outboxStore;
    private final ObjectProvider<JmsTemplate> jmsTemplateProvider;
    private final PulseGridTransitionMetrics metrics;

    public OutboxPublisher(
            OutboxMessageStore outboxStore,
            @Qualifier("topicJmsTemplate") ObjectProvider<JmsTemplate> jmsTemplateProvider,
            PulseGridTransitionMetrics metrics
    ) {
        this.outboxStore = outboxStore;
        this.jmsTemplateProvider = jmsTemplateProvider;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.outbox.poll-interval-ms:1000}")
    public void publishPendingBatch() {
        JmsTemplate jmsTemplate = jmsTemplateProvider.getIfAvailable();
        if (jmsTemplate == null) {
            return;
        }

        for (OutboxMessage message : outboxStore.claimDueBatch()) {
            publishOne(jmsTemplate, message);
        }
    }

    private void publishOne(JmsTemplate jmsTemplate, OutboxMessage message) {
        try {
            jmsTemplate.convertAndSend(message.topic(), message.payload(), jmsMessage -> {
                jmsMessage.setJMSCorrelationID(message.correlationId().toString());
                jmsMessage.setStringProperty("pulsegrid_message_id", message.id().toString());
                jmsMessage.setStringProperty("pulsegrid_correlation_id", message.correlationId().toString());
                jmsMessage.setStringProperty("pulsegrid_message_type", message.eventType());
                jmsMessage.setStringProperty("pulsegrid_message_version", "v1");
                jmsMessage.setBooleanProperty(
                        SupportedProperty.SOLACE_JMS_PROP_DEAD_MSG_QUEUE_ELIGIBLE, true);
                return jmsMessage;
            });
            outboxStore.markPublished(message.id());
            metrics.outboxPublished(message.publishAttempts());
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to publish outbox message {} to {} on attempt {}.",
                    message.id(),
                    message.topic(),
                    message.publishAttempts() + 1,
                    ex
            );
            outboxStore.markPublishFailed(message.id(), message.publishAttempts(), ex.getMessage());
            metrics.outboxPublishFailed(message.publishAttempts());
        }
    }
}
