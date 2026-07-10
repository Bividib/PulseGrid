package com.pulsegrid.worker.artifacts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.config.WorkerProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LocalArtifactStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void preparesAttemptDirectoryAndMetadataInsideConfiguredRoot() throws Exception {
        LocalArtifactStore store = new LocalArtifactStore(properties(), new ObjectMapper().findAndRegisterModules());
        RunAttemptCommand command = command();

        AttemptArtifactPaths paths = store.prepare(command);
        store.writeStartedMetadata(command, paths, "container-1", Instant.parse("2026-06-20T12:00:00Z"));
        store.writeTerminalMetadata(
                command,
                paths,
                "container-1",
                0,
                "SUCCEEDED",
                null,
                Instant.parse("2026-06-20T12:00:00Z"),
                Instant.parse("2026-06-20T12:00:02Z")
        );

        assertThat(paths.attemptDirectory()).startsWith(tempDir.toAbsolutePath().normalize());
        assertThat(Files.exists(paths.stdoutPath())).isTrue();
        assertThat(Files.exists(paths.stderrPath())).isTrue();
        assertThat(Files.readString(paths.metadataPath()))
                .contains("container-1")
                .contains("\"startedAt\" : \"2026-06-20T12:00:00Z\"")
                .contains("\"finishedAt\" : \"2026-06-20T12:00:02Z\"");
    }

    private WorkerProperties properties() {
        return new WorkerProperties(
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                2,
                2048,
                null,
                "q.pulsegrid.worker.eu.worker-eu-a",
                tempDir.toString(),
                Map.of("tier", "small")
        );
    }

    private RunAttemptCommand command() {
        return new RunAttemptCommand(
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("40000000-0000-0000-0000-000000000001"),
                1,
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                1,
                "fence-1",
                "alpine:latest",
                "echo hello",
                Map.of("MODE", "test"),
                1,
                512,
                null,
                60
        );
    }
}
