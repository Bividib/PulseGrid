package com.pulsegrid.worker.executor;

import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;

import java.time.Duration;

public interface JobExecutor {
    ExecutionHandle start(RunAttemptCommand command, AttemptArtifactPaths artifactPaths);

    ExecutionResult await(ExecutionHandle handle, Duration timeout);

    void cancel(ExecutionHandle handle);
}
