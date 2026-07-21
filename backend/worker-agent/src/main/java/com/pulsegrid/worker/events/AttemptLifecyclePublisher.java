package com.pulsegrid.worker.events;

import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;

import java.time.Instant;

public interface AttemptLifecyclePublisher {
    void publishStarted(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            Instant startedAt
    );

    void publishCompleted(RunAttemptCommand command, AttemptArtifactPaths paths, Instant finishedAt);

    void publishFailed(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            Integer exitCode,
            String failureReason,
            Instant finishedAt
    );

    void publishCancelled(RunAttemptCommand command, AttemptArtifactPaths paths, String reason, Instant cancelledAt);
}
