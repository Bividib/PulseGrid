package com.pulsegrid.controlplane.operational;

import java.time.Instant;

public record DashboardSummary(
        long totalJobs,
        long activeJobs,
        long queuedJobs,
        long terminalJobs,
        long healthyClusters,
        long totalClusters,
        long healthyWorkers,
        long totalWorkers,
        Instant generatedAt
) {}
