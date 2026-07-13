package com.pulsegrid.controlplane.scheduler.policy;

import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.common.scheduling.RegionConstraint;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AdditionalJobPoliciesTest {
    private static final Instant NOW=Instant.parse("2026-07-13T12:00:00Z");
    @Test void shortestJobFirstUsesFifoForMissingEstimate(){var older=job(1,null,NOW.minusSeconds(20),null);var shorter=job(2,5,NOW.minusSeconds(10),null);assertThat(new ShortestJobFirstPolicy().chooseJob(List.of(older,shorter))).contains(shorter);}
    @Test void priorityAgingPreventsOldWorkFromStarving(){var old=job(1,30,NOW.minusSeconds(1800),null);var fresh=job(5,30,NOW.minusSeconds(1),null);assertThat(new PriorityAgingJobSelectionPolicy(Clock.fixed(NOW,ZoneOffset.UTC),300).chooseJob(List.of(fresh,old))).contains(old);}
    @Test void leastSlackPrefersTightDeadlineAndFallsBackDeterministically(){var tight=job(1,120,NOW.minusSeconds(5),NOW.plusSeconds(150));var loose=job(2,20,NOW.minusSeconds(10),NOW.plusSeconds(300));assertThat(new LeastSlackJobSelectionPolicy(Clock.fixed(NOW,ZoneOffset.UTC),300).chooseJob(List.of(loose,tight))).contains(tight);}
    private JobCandidate job(int suffix,Integer estimate,Instant queued,Instant deadline){return new JobCandidate(new UUID(0,suffix),new UUID(1,suffix),JobStatus.QUEUED,queued,null,0,estimate,deadline,new RegionConstraint(RegionMode.ANY,null),ResourceProfile.of(1,256,null),Map.of());}
}
