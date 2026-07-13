package com.pulsegrid.controlplane.jobs;

import java.time.Instant;
import java.util.UUID;

public record JobAttemptView(
        UUID attemptId,
        UUID jobId,
        int attemptNumber,
        String status,
        UUID clusterId,
        String clusterName,
        String region,
        UUID workerId,
        String workerName,
        Instant startedAt,
        Instant finishedAt,
        Integer exitCode,
        String failureSummary,
        boolean stdoutAvailable,
        boolean stderrAvailable,
        boolean artifactAvailable
) {
}
