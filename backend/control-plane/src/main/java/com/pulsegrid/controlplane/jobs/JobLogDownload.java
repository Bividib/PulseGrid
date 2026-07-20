package com.pulsegrid.controlplane.jobs;
import java.nio.file.Path;
import java.util.UUID;
public record JobLogDownload(UUID jobId, UUID attemptId, String stream, Path path, long bytes, boolean truncated) {}
