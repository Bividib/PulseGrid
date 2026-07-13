package com.pulsegrid.controlplane.jobs;

import org.springframework.stereotype.Service;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;

import java.util.UUID;

@Service
public class DefaultJobCancellationService implements JobCancellationService {
    private final JobCancellationRepository repository;
    private final PulseGridTransitionMetrics metrics;

    public DefaultJobCancellationService(
            JobCancellationRepository repository,
            PulseGridTransitionMetrics metrics
    ) {
        this.repository = repository;
        this.metrics = metrics;
    }

    @Override
    public JobCancellationResult cancel(UUID userId, UUID jobId, JobCancellationRequest request) {
        JobCancellationRequest effectiveRequest = request == null
                ? new JobCancellationRequest(null)
                : request;
        JobCancellationResult result = repository.cancel(userId, jobId, effectiveRequest.normalizedReason());
        metrics.cancellationCompleted(result.status());
        if (result.status() == JobCancellationStatus.NOT_FOUND) {
            throw new java.util.NoSuchElementException("Job " + jobId + " was not found.");
        }
        return result;
    }
}
