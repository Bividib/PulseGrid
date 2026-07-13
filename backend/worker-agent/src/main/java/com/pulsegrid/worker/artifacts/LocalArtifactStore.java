package com.pulsegrid.worker.artifacts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.config.WorkerProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class LocalArtifactStore implements ArtifactStore {
    private final Path root;
    private final ObjectMapper objectMapper;

    public LocalArtifactStore(WorkerProperties properties, ObjectMapper objectMapper) {
        this.root = Path.of(properties.artifactRoot()).toAbsolutePath().normalize();
        this.objectMapper = objectMapper;
    }

    @Override
    public AttemptArtifactPaths prepare(RunAttemptCommand command) {
        Path attemptDir = root
                .resolve("jobs")
                .resolve(command.jobId().toString())
                .resolve("attempts")
                .resolve(command.attemptId().toString())
                .normalize();
        ensureInsideRoot(attemptDir);
        Path outputs = attemptDir.resolve("outputs");
        try {
            Files.createDirectories(outputs);
            Path stdout = attemptDir.resolve("stdout.log");
            Path stderr = attemptDir.resolve("stderr.log");
            if (Files.notExists(stdout)) {
                Files.createFile(stdout);
            }
            if (Files.notExists(stderr)) {
                Files.createFile(stderr);
            }
            return new AttemptArtifactPaths(
                    attemptDir,
                    stdout,
                    stderr,
                    attemptDir.resolve("metadata.json"),
                    outputs
            );
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to prepare artifact directory " + attemptDir + ".", ex);
        }
    }

    @Override
    public void writeStartedMetadata(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            Instant startedAt
    ) {
        writeMetadata(command, paths, executionId, null, "RUNNING", null, startedAt, null);
    }

    @Override
    public void writeTerminalMetadata(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            Integer exitCode,
            String terminalStatus,
            String reason,
            Instant startedAt,
            Instant finishedAt
    ) {
        writeMetadata(command, paths, executionId, exitCode, terminalStatus, reason, startedAt, finishedAt);
    }

    private void writeMetadata(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            Integer exitCode,
            String status,
            String reason,
            Instant startedAt,
            Instant finishedAt
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("jobId", command.jobId());
        metadata.put("attemptId", command.attemptId());
        metadata.put("attemptNumber", command.attemptNumber());
        metadata.put("workerId", command.workerId());
        metadata.put("workerName", command.workerName());
        metadata.put("region", command.region());
        metadata.put("assignmentGeneration", command.assignmentGeneration());
        metadata.put("executionId", executionId);
        metadata.put("image", command.image());
        metadata.put("command", command.command());
        metadata.put("status", status);
        metadata.put("exitCode", exitCode);
        metadata.put("reason", reason);
        metadata.put("startedAt", timestamp(startedAt));
        metadata.put("finishedAt", timestamp(finishedAt));
        metadata.put("stdoutPath", paths.stdoutPathString());
        metadata.put("stderrPath", paths.stderrPathString());
        metadata.put("artifactDir", paths.attemptDirectoryString());

        try {
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(paths.metadataPath().toFile(), metadata);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to write attempt metadata " + paths.metadataPath() + ".", ex);
        }
    }

    private void ensureInsideRoot(Path path) {
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("Artifact path escapes configured root: " + path);
        }
    }

    private String timestamp(Instant instant) {
        return instant == null ? null : instant.toString();
    }
}
