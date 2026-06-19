package com.pulsegrid.controlplane.support;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;

import java.time.Instant;
import java.util.Map;

public final class JobSubmissionRequests {
    private JobSubmissionRequests() {
    }

    public static JobSubmissionRequest valid() {
        return valid(null);
    }

    public static JobSubmissionRequest valid(Instant scheduledFor) {
        return new JobSubmissionRequest(
                null,
                "Example research job",
                "python:3.11",
                "python -c \"print('hello')\"",
                Map.of(),
                "eu",
                RegionMode.PREFER,
                1,
                512,
                null,
                0,
                600,
                2,
                30,
                scheduledFor,
                Map.of("project", "test")
        );
    }
}
