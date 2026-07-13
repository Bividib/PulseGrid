package com.pulsegrid.controlplane.jobs;

import java.util.UUID;

public interface JobCancellationService {
    JobCancellationResult cancel(UUID userId, UUID jobId, JobCancellationRequest request);
}
