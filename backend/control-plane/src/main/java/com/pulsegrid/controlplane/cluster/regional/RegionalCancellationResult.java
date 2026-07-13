package com.pulsegrid.controlplane.cluster.regional;

import java.util.UUID;

public record RegionalCancellationResult(
        RegionalCancellationStatus status,
        UUID jobId,
        UUID attemptId,
        UUID workerId,
        String message
) {
    public static RegionalCancellationResult dispatched(UUID jobId, UUID attemptId, UUID workerId) {
        return new RegionalCancellationResult(
                RegionalCancellationStatus.DISPATCHED,
                jobId,
                attemptId,
                workerId,
                "Worker cancellation command was dispatched."
        );
    }

    public static RegionalCancellationResult skipped(
            RegionalCancellationStatus status,
            UUID jobId,
            UUID attemptId,
            UUID workerId,
            String message
    ) {
        return new RegionalCancellationResult(status, jobId, attemptId, workerId, message);
    }
}
