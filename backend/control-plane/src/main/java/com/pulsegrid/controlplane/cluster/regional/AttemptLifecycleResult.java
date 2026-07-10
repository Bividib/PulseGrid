package com.pulsegrid.controlplane.cluster.regional;

import java.util.UUID;

public record AttemptLifecycleResult(
        AttemptLifecycleStatus status,
        UUID jobId,
        UUID attemptId,
        String message
) {
    public boolean recorded() {
        return status == AttemptLifecycleStatus.RECORDED;
    }

    public static AttemptLifecycleResult recorded(UUID jobId, UUID attemptId, String message) {
        return new AttemptLifecycleResult(AttemptLifecycleStatus.RECORDED, jobId, attemptId, message);
    }

    public static AttemptLifecycleResult duplicate(UUID jobId, UUID attemptId, String message) {
        return new AttemptLifecycleResult(AttemptLifecycleStatus.DUPLICATE, jobId, attemptId, message);
    }

    public static AttemptLifecycleResult stale(UUID jobId, UUID attemptId, String message) {
        return new AttemptLifecycleResult(AttemptLifecycleStatus.STALE, jobId, attemptId, message);
    }
}
