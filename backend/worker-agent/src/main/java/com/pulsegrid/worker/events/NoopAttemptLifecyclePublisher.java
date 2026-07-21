package com.pulsegrid.worker.events;

import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@ConditionalOnProperty(name = "pulsegrid.messaging.jms-enabled", havingValue = "false", matchIfMissing = true)
public class NoopAttemptLifecyclePublisher implements AttemptLifecyclePublisher {
    private static final Logger log = LoggerFactory.getLogger(NoopAttemptLifecyclePublisher.class);

    @Override
    public void publishStarted(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            Instant startedAt
    ) {
        log.info("JMS disabled; not publishing attempt.started for attempt {}.", command.attemptId());
    }

    @Override
    public void publishCompleted(RunAttemptCommand command, AttemptArtifactPaths paths, Instant finishedAt) {
        log.info("JMS disabled; not publishing attempt.completed for attempt {}.", command.attemptId());
    }

    @Override
    public void publishFailed(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            Integer exitCode,
            String failureReason,
            Instant finishedAt
    ) {
        log.info("JMS disabled; not publishing attempt.failed for attempt {}.", command.attemptId());
    }

    @Override
    public void publishCancelled(RunAttemptCommand command, AttemptArtifactPaths paths, String reason, Instant cancelledAt) {
        log.info("JMS disabled; not publishing attempt.cancelled for attempt {}.", command.attemptId());
    }
}
