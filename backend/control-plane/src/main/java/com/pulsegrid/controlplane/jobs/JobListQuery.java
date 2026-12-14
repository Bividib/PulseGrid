package com.pulsegrid.controlplane.jobs;

import com.pulsegrid.controlplane.api.BadRequestException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import com.pulsegrid.common.domain.JobStatus;

public record JobListQuery(String q, List<String> statuses, String region, UUID workerId, String workerName, Integer priority,
                           Instant createdFrom, Instant createdTo, int page, int size, String sort) {
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "j.created_at", "queuedAt", "j.queued_at", "startedAt", "j.started_at",
            "finishedAt", "j.finished_at", "priority", "s.priority", "status", "j.status");

    public JobListQuery {
        statuses = statuses == null ? List.of() : statuses.stream().map(status -> {
            try {
                return JobStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)).name();
            } catch (RuntimeException exception) {
                throw new BadRequestException("Unsupported job status: " + status + ".");
            }
        }).distinct().toList();
        workerName = workerName == null ? null : workerName.trim();
        if (workerName != null && workerName.length() > 100)
            throw new BadRequestException("Worker search must be 100 characters or fewer.");
        if (page < 0) throw new BadRequestException("Page must be zero or greater.");
        if (size < 1 || size > 100) throw new BadRequestException("Size must be between 1 and 100.");
        if (createdFrom != null && createdTo != null && createdFrom.isAfter(createdTo)) throw new BadRequestException("createdFrom must not be after createdTo.");
        if (priority != null && (priority < 0 || priority > 10)) throw new BadRequestException("Priority must be between 0 and 10.");
        sort = sort == null || sort.isBlank() ? "createdAt,desc" : sort;
        String[] parts = sort.split(",", -1);
        if (parts.length != 2 || !SORT_COLUMNS.containsKey(parts[0]) || !(parts[1].equals("asc") || parts[1].equals("desc")))
            throw new BadRequestException("Unsupported job sort.");
    }
    public String orderBy() { String[] p=sort.split(","); return SORT_COLUMNS.get(p[0])+" "+p[1].toUpperCase(Locale.ROOT)+", j.id "+p[1].toUpperCase(Locale.ROOT); }
    public long offset() { return Math.multiplyExact((long) page, size); }
}
