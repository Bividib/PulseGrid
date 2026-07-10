package com.pulsegrid.controlplane.jobs;

import java.util.List;
import java.util.UUID;

public interface JobRuntimeReader {
    List<JobAttemptView> listAttempts(UUID jobId);

    List<JobEventView> listEvents(UUID jobId);

    JobLogTail tailLog(UUID jobId, UUID attemptId, String stream, int maxLines);
}
