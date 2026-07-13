package com.pulsegrid.controlplane.jobs;

import java.util.UUID;

public interface JobCancellationRepository {
    JobCancellationResult cancel(UUID userId, UUID jobId, String reason);
}
