package com.pulsegrid.controlplane.jobs;

import java.util.List;

public record JobPage(List<JobSummary> items, int page, int size, long totalItems, int totalPages, String sort) {}
