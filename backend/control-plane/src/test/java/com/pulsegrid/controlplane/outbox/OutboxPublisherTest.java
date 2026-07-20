package com.pulsegrid.controlplane.outbox;

import jakarta.jms.Message;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.core.MessagePostProcessor;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import com.solacesystems.jms.SupportedProperty;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class OutboxPublisherTest {
    private final OutboxMessageStore outboxStore = mock(OutboxMessageStore.class);
    private final ObjectProvider<JmsTemplate> templateProvider = mock(ObjectProvider.class);
    private final JmsTemplate jmsTemplate = mock(JmsTemplate.class);
    private final PulseGridTransitionMetrics metrics = mock(PulseGridTransitionMetrics.class);
    private final OutboxPublisher publisher = new OutboxPublisher(outboxStore, templateProvider, metrics);

    @Test
    void successfulPublishAddsIdentityHeadersAndMarksMessagePublished() throws Exception {
        OutboxMessage message = message(0);
        when(templateProvider.getIfAvailable()).thenReturn(jmsTemplate);
        when(outboxStore.claimDueBatch()).thenReturn(List.of(message));

        publisher.publishPendingBatch();

        ArgumentCaptor<MessagePostProcessor> processor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        verify(jmsTemplate).convertAndSend(eq(message.topic()), eq(message.payload()), processor.capture());
        Message jmsMessage = mock(Message.class);
        processor.getValue().postProcessMessage(jmsMessage);
        verify(jmsMessage).setJMSCorrelationID(message.correlationId().toString());
        verify(jmsMessage).setStringProperty("pulsegrid_message_id", message.id().toString());
        verify(jmsMessage).setStringProperty("pulsegrid_message_type", message.eventType());
        verify(jmsMessage).setStringProperty("pulsegrid_message_version", "v1");
        verify(jmsMessage).setBooleanProperty(
                SupportedProperty.SOLACE_JMS_PROP_DEAD_MSG_QUEUE_ELIGIBLE, true);
        verify(outboxStore).markPublished(message.id());
        verify(outboxStore, never()).markPublishFailed(any(), any(Integer.class), any());
    }

    @Test
    void brokerFailureLeavesMessageForStoreRetryAccounting() {
        OutboxMessage message = message(2);
        when(templateProvider.getIfAvailable()).thenReturn(jmsTemplate);
        when(outboxStore.claimDueBatch()).thenReturn(List.of(message));
        doThrow(new IllegalStateException("broker unavailable"))
                .when(jmsTemplate)
                .convertAndSend(eq(message.topic()), eq(message.payload()), any());

        publisher.publishPendingBatch();

        verify(outboxStore, never()).markPublished(message.id());
        verify(outboxStore).markPublishFailed(message.id(), 2, "broker unavailable");
    }

    @Test
    void oneFailedMessageDoesNotPreventLaterMessagesPublishing() {
        OutboxMessage first = message(0);
        OutboxMessage second = message(0);
        when(templateProvider.getIfAvailable()).thenReturn(jmsTemplate);
        when(outboxStore.claimDueBatch()).thenReturn(List.of(first, second));
        doThrow(new IllegalStateException("first failed"))
                .doNothing()
                .when(jmsTemplate)
                .convertAndSend(any(String.class), any(String.class), any());

        publisher.publishPendingBatch();

        verify(outboxStore).markPublishFailed(first.id(), 0, "first failed");
        verify(outboxStore).markPublished(second.id());
    }

    @Test
    void missingJmsTemplateDoesNotClaimRows() {
        when(templateProvider.getIfAvailable()).thenReturn(null);

        publisher.publishPendingBatch();

        verify(outboxStore, never()).claimDueBatch();
    }

    private OutboxMessage message(int attempts) {
        return new OutboxMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "job.queued",
                "pulsegrid/job/queued/v1",
                "{\"eventType\":\"job.queued\"}",
                attempts
        );
    }
}
