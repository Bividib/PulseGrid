package com.pulsegrid.controlplane.jobs;

import java.util.UUID;

public interface JobCancellationRepository {
    JobCancellationResult cancel(UUID jobId, String reason);
}
