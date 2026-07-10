package com.pulsegrid.worker.artifacts;

import com.pulsegrid.common.messaging.commands.RunAttemptCommand;

import java.time.Instant;

public interface ArtifactStore {
    AttemptArtifactPaths prepare(RunAttemptCommand command);

    void writeStartedMetadata(RunAttemptCommand command, AttemptArtifactPaths paths, String executionId, Instant startedAt);

    void writeTerminalMetadata(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            Integer exitCode,
            String terminalStatus,
            String reason,
            Instant startedAt,
            Instant finishedAt
    );
}
