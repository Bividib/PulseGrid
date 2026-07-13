package com.pulsegrid.controlplane.scheduler.policy;
import java.util.*;
public final class ShortestJobFirstPolicy implements GlobalJobSelectionPolicy{
 public Optional<JobCandidate> chooseJob(List<JobCandidate> jobs){return jobs.stream().min(Comparator.comparingInt((JobCandidate j)->j.estimatedRuntimeSeconds()==null?Integer.MAX_VALUE:j.estimatedRuntimeSeconds()).thenComparing(JobCandidate::queuedAt).thenComparing(JobCandidate::jobId));}
}
