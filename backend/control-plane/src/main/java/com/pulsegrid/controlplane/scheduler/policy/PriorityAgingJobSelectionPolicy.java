package com.pulsegrid.controlplane.scheduler.policy;
import java.time.Clock;import java.time.Duration;import java.util.*;
public final class PriorityAgingJobSelectionPolicy implements GlobalJobSelectionPolicy{
 private final Clock clock;private final long agingSeconds;
 public PriorityAgingJobSelectionPolicy(){this(Clock.systemUTC(),300);}public PriorityAgingJobSelectionPolicy(Clock clock,long agingSeconds){this.clock=clock;this.agingSeconds=agingSeconds;}
 public Optional<JobCandidate> chooseJob(List<JobCandidate> jobs){var now=clock.instant();return jobs.stream().min(Comparator.<JobCandidate>comparingLong(j->-(j.priority()+Math.max(0,Duration.between(j.queuedAt(),now).toSeconds()/agingSeconds))).thenComparing(JobCandidate::queuedAt).thenComparing(JobCandidate::jobId));}
}
