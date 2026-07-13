package com.pulsegrid.controlplane.scheduler.policy;

import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.common.scheduling.RegionConstraint;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FifoJobSelectionPolicyTest {
    private final FifoJobSelectionPolicy policy = new FifoJobSelectionPolicy();

    @Test
    void choosesEarliestQueuedJob() {
        JobCandidate later = job("00000000-0000-0000-0000-000000000002", "2026-06-19T12:05:00Z");
        JobCandidate earlier = job("00000000-0000-0000-0000-000000000001", "2026-06-19T12:00:00Z");

        assertThat(policy.chooseJob(List.of(later, earlier))).contains(earlier);
    }

    @Test
    void usesJobIdAsStableTieBreaker() {
        JobCandidate first = job("00000000-0000-0000-0000-000000000001", "2026-06-19T12:00:00Z");
        JobCandidate second = job("00000000-0000-0000-0000-000000000002", "2026-06-19T12:00:00Z");

        assertThat(policy.chooseJob(List.of(second, first))).contains(first);
    }

    private JobCandidate job(String jobId, String queuedAt) {
        return new JobCandidate(
                UUID.fromString(jobId),
                UUID.randomUUID(),
                JobStatus.QUEUED,
                Instant.parse(queuedAt),
                null,
                0,
                60,
                new RegionConstraint(RegionMode.ANY, null),
                ResourceProfile.of(1, 512, null),
                Map.of()
        );
    }
}
