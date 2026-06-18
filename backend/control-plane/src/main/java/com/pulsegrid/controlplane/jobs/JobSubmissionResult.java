package com.pulsegrid.controlplane.jobs;

import java.util.UUID;

public record JobSubmissionResult(UUID submissionId, UUID jobId, String status) {
}

