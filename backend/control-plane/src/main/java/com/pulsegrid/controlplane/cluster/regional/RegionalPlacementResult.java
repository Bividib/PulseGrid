package com.pulsegrid.controlplane.cluster.regional;

import java.util.UUID;

public record RegionalPlacementResult(
        RegionalPlacementStatus status,
        UUID jobId,
        UUID attemptId,
        UUID workerId,
        String message
) {
    public RegionalPlacementResult {
        if (status == null) {
            throw new IllegalArgumentException("status must not be null.");
        }
    }

    public boolean assigned() {
        return status == RegionalPlacementStatus.ASSIGNED;
    }

    public static RegionalPlacementResult assigned(UUID jobId, UUID attemptId, UUID workerId) {
        return new RegionalPlacementResult(
                RegionalPlacementStatus.ASSIGNED,
                jobId,
                attemptId,
                workerId,
                "Attempt assigned to worker."
        );
    }

    public static RegionalPlacementResult skipped(
            RegionalPlacementStatus status,
            UUID jobId,
            UUID attemptId,
            UUID workerId,
            String message
    ) {
        if (status == RegionalPlacementStatus.ASSIGNED) {
            throw new IllegalArgumentException("Use assigned(...) for successful placement.");
        }
        return new RegionalPlacementResult(status, jobId, attemptId, workerId, message);
    }
}
