package com.pulsegrid.controlplane.scheduler.policy;
import java.time.*;import java.util.*;
public final class LeastSlackJobSelectionPolicy implements GlobalJobSelectionPolicy{
 private final Clock clock;private final int fallbackEstimate;public LeastSlackJobSelectionPolicy(){this(Clock.systemUTC(),300);}public LeastSlackJobSelectionPolicy(Clock c,int fallback){clock=c;fallbackEstimate=fallback;}
 public Optional<JobCandidate> chooseJob(List<JobCandidate> jobs){var now=clock.instant();return jobs.stream().min(Comparator.comparing((JobCandidate j)->j.deadlineAt()==null).thenComparingLong(j->j.deadlineAt()==null?Long.MAX_VALUE:Duration.between(now,j.deadlineAt()).toSeconds()-(j.estimatedRuntimeSeconds()==null?fallbackEstimate:j.estimatedRuntimeSeconds())).thenComparing(JobCandidate::queuedAt).thenComparing(JobCandidate::jobId));}
}
