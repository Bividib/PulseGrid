package com.pulsegrid.controlplane.jobs;

import java.time.Instant;
import java.util.UUID;

public record JobSummary(
        UUID id,
        String name,
        String image,
        String command,
        String status,
        Instant queuedAt,
        Instant startedAt,
        Instant finishedAt
) {
}
