package com.pulsegrid.controlplane.jobs;

import java.util.UUID;

public interface JobCancellationService {
    JobCancellationResult cancel(UUID jobId, JobCancellationRequest request);
}
