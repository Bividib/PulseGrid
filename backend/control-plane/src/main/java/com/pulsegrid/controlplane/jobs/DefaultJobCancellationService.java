package com.pulsegrid.controlplane.jobs;

import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class DefaultJobCancellationService implements JobCancellationService {
    private final JobCancellationRepository repository;

    public DefaultJobCancellationService(JobCancellationRepository repository) {
        this.repository = repository;
    }

    @Override
    public JobCancellationResult cancel(UUID jobId, JobCancellationRequest request) {
        JobCancellationRequest effectiveRequest = request == null
                ? new JobCancellationRequest(null)
                : request;
        return repository.cancel(jobId, effectiveRequest.normalizedReason());
    }
}
