package com.pulsegrid.controlplane.jobs;

import java.util.List;
import java.util.UUID;

public record JobLogTail(
        UUID jobId,
        UUID attemptId,
        String stream,
        boolean available,
        int maxLines,
        List<String> lines
) {
}
