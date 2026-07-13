package com.pulsegrid.worker.executor;

import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;

import java.time.Instant;

public record ExecutionHandle(
        RunAttemptCommand command,
        String executionId,
        AttemptArtifactPaths artifactPaths,
        Instant startedAt
) {
}
