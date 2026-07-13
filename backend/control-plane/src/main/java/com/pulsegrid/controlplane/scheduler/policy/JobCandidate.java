package com.pulsegrid.controlplane.scheduler.policy;

import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.common.scheduling.RegionConstraint;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record JobCandidate(
        UUID jobId,
        UUID submissionId,
        JobStatus status,
        Instant queuedAt,
        Instant nextRetryAt,
        int priority,
        Integer estimatedRuntimeSeconds,
        Instant deadlineAt,
        RegionConstraint regionConstraint,
        ResourceProfile resources,
        Map<String, String> tags
) {
    public JobCandidate(UUID jobId, UUID submissionId, JobStatus status, Instant queuedAt, Instant nextRetryAt,
            int priority, Integer estimatedRuntimeSeconds, RegionConstraint regionConstraint, ResourceProfile resources,
            Map<String,String> tags) {
        this(jobId,submissionId,status,queuedAt,nextRetryAt,priority,estimatedRuntimeSeconds,null,regionConstraint,resources,tags);
    }
    public JobCandidate {
        if (regionConstraint == null) {
            throw new IllegalArgumentException("regionConstraint must not be null.");
        }
        if (resources == null) {
            throw new IllegalArgumentException("resources must not be null.");
        }
        tags = Map.copyOf(tags == null ? Map.of() : tags);
    }
}
