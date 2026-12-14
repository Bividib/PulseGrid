package com.pulsegrid.worker.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.AttemptCancelledEvent;
import com.pulsegrid.common.events.AttemptCompletedEvent;
import com.pulsegrid.common.events.AttemptFailedEvent;
import com.pulsegrid.common.events.AttemptStartedEvent;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;
import com.solacesystems.jms.SupportedProperty;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@ConditionalOnProperty(name = "pulsegrid.messaging.jms-enabled", havingValue = "true")
public class JmsAttemptLifecyclePublisher implements AttemptLifecyclePublisher {
    private final ObjectMapper objectMapper;
    private final JmsTemplate jmsTemplate;

    public JmsAttemptLifecyclePublisher(
            ObjectMapper objectMapper,
            @Qualifier("topicJmsTemplate") JmsTemplate jmsTemplate
    ) {
        this.objectMapper = objectMapper;
        this.jmsTemplate = jmsTemplate;
    }

    @Override
    public void publishStarted(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            Instant startedAt
    ) {
        AttemptStartedEvent event = new AttemptStartedEvent(
                command.jobId(),
                command.attemptId(),
                command.attemptNumber(),
                command.workerId(),
                command.workerName(),
                command.region(),
                command.assignmentGeneration(),
                command.fencingToken(),
                executionId,
                paths.stdoutPathString(),
                paths.stderrPathString(),
                paths.attemptDirectoryString(),
                startedAt
        );
        publish(MessageTypes.ATTEMPT_STARTED, TopicNames.attemptStarted(command.region(), command.workerName()), command, event);
    }

    @Override
    public void publishCompleted(RunAttemptCommand command, AttemptArtifactPaths paths, Instant finishedAt) {
        AttemptCompletedEvent event = new AttemptCompletedEvent(
                command.jobId(),
                command.attemptId(),
                command.attemptNumber(),
                command.workerId(),
                command.workerName(),
                command.region(),
                command.assignmentGeneration(),
                command.fencingToken(),
                0,
                paths.stdoutPathString(),
                paths.stderrPathString(),
                paths.attemptDirectoryString(),
                finishedAt
        );
        publish(MessageTypes.ATTEMPT_COMPLETED, TopicNames.attemptCompleted(command.region(), command.workerName()), command, event);
    }

    @Override
    public void publishFailed(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            Integer exitCode,
            String failureReason,
            Instant finishedAt
    ) {
        AttemptFailedEvent event = new AttemptFailedEvent(
                command.jobId(),
                command.attemptId(),
                command.attemptNumber(),
                command.workerId(),
                command.workerName(),
                command.region(),
                command.assignmentGeneration(),
                command.fencingToken(),
                exitCode,
                failureReason,
                paths.stdoutPathString(),
                paths.stderrPathString(),
                paths.attemptDirectoryString(),
                finishedAt
        );
        publish(MessageTypes.ATTEMPT_FAILED, TopicNames.attemptFailed(command.region(), command.workerName()), command, event);
    }

    @Override
    public void publishCancelled(RunAttemptCommand command, AttemptArtifactPaths paths, String reason, Instant cancelledAt) {
        AttemptCancelledEvent event = new AttemptCancelledEvent(
                command.jobId(),
                command.attemptId(),
                command.attemptNumber(),
                command.workerId(),
                command.workerName(),
                command.region(),
                command.assignmentGeneration(),
                command.fencingToken(),
                reason,
                cancelledAt
        );
        publish(MessageTypes.ATTEMPT_CANCELLED, TopicNames.attemptCancelled(command.region(), command.workerName()), command, event);
    }

    private void publish(String messageType, String topic, RunAttemptCommand command, Object payload) {
        try {
            EventEnvelope<Object> envelope = EventEnvelope.of(messageType, command.jobId(), payload);
            jmsTemplate.convertAndSend(
                    topic,
                    objectMapper.writeValueAsString(envelope),
                    message -> {
                        message.setJMSCorrelationID(envelope.correlationId().toString());
                        message.setStringProperty("pulsegrid_message_id", envelope.eventId().toString());
                        message.setStringProperty("pulsegrid_correlation_id", envelope.correlationId().toString());
                        message.setStringProperty("pulsegrid_message_type", envelope.eventType());
                        message.setStringProperty("pulsegrid_message_version", envelope.version());
                        message.setBooleanProperty(
                                SupportedProperty.SOLACE_JMS_PROP_DEAD_MSG_QUEUE_ELIGIBLE, true);
                        return message;
                    }
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish worker lifecycle event " + messageType + ".", ex);
        }
    }
}
