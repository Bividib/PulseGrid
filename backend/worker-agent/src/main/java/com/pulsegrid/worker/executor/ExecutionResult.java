package com.pulsegrid.worker.executor;

import java.time.Instant;

public record ExecutionResult(
        int exitCode,
        String failureReason,
        Instant finishedAt
) {
    public boolean succeeded() {
        return exitCode == 0;
    }

    public static ExecutionResult succeeded(Instant finishedAt) {
        return new ExecutionResult(0, null, finishedAt);
    }

    public static ExecutionResult failed(int exitCode, String reason, Instant finishedAt) {
        return new ExecutionResult(exitCode, reason, finishedAt);
    }
}
