package com.pulsegrid.controlplane.jobs;

import java.util.List;
import java.util.UUID;

public interface JobRuntimeReader {
    List<JobAttemptView> listAttempts(UUID userId, UUID jobId);

    List<JobEventView> listEvents(UUID userId, UUID jobId);

    JobLogTail tailLog(UUID userId, UUID jobId, UUID attemptId, String stream, int maxLines);
    JobLogDownload downloadLog(UUID userId, UUID jobId, UUID attemptId, String stream);
}
