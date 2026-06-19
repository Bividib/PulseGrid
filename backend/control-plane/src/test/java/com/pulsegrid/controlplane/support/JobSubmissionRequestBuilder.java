package com.pulsegrid.controlplane.support;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;

import java.time.Instant;
import java.util.Map;

public class JobSubmissionRequestBuilder {
    private String preferredRegion = "eu";
    private RegionMode regionMode = RegionMode.PREFER;
    private int requestedCpu = 1;
    private int requestedMemoryMb = 512;
    private Integer requestedVramMb;

    public JobSubmissionRequestBuilder preferredRegion(String preferredRegion) {
        this.preferredRegion = preferredRegion;
        return this;
    }

    public JobSubmissionRequestBuilder regionMode(RegionMode regionMode) {
        this.regionMode = regionMode;
        return this;
    }

    public JobSubmissionRequestBuilder resources(int cpu, int memoryMb, Integer vramMb) {
        this.requestedCpu = cpu;
        this.requestedMemoryMb = memoryMb;
        this.requestedVramMb = vramMb;
        return this;
    }

    public JobSubmissionRequest build() {
        return new JobSubmissionRequest(
                null,
                "Example research job",
                "python:3.11",
                "python -c \"print('hello')\"",
                Map.of(),
                preferredRegion,
                regionMode,
                requestedCpu,
                requestedMemoryMb,
                requestedVramMb,
                0,
                600,
                2,
                30,
                Instant.parse("2026-06-19T12:00:00Z"),
                Map.of("project", "test")
        );
    }
}
