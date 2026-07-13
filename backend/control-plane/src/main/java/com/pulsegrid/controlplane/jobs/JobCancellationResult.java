package com.pulsegrid.controlplane.jobs;

import java.util.UUID;

public record JobCancellationResult(
        JobCancellationStatus status,
        UUID jobId,
        UUID attemptId,
        String message
) {
    public static JobCancellationResult of(JobCancellationStatus status, UUID jobId, UUID attemptId, String message) {
        return new JobCancellationResult(status, jobId, attemptId, message);
    }
}
