package com.pulsegrid.controlplane.cluster.configuration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LocalWorkerProcessServiceTest {
    @TempDir
    Path runtimeDirectory;

    @Test
    void rejectsReusedPidWhenRecordedStartTimeDoesNotMatch() throws Exception {
        Path pids = Files.createDirectories(runtimeDirectory.resolve("pids"));
        long currentPid = ProcessHandle.current().pid();
        Files.writeString(pids.resolve("worker-test.pid"), Long.toString(currentPid));
        Files.writeString(pids.resolve("worker-test.pid.started"), "2000-01-01T00:00:00Z");
        LocalWorkerProcessService service = new LocalWorkerProcessService("", runtimeDirectory.toString(), ".");

        assertThat(service.isRunning(java.util.UUID.randomUUID(), "worker-test")).isFalse();
    }

    @Test
    void acceptsPidOnlyWhenProcessStartIdentityMatches() throws Exception {
        Path pids = Files.createDirectories(runtimeDirectory.resolve("pids"));
        ProcessHandle current = ProcessHandle.current();
        Files.writeString(pids.resolve("worker-test.pid"), Long.toString(current.pid()));
        Files.writeString(pids.resolve("worker-test.pid.started"),
                current.info().startInstant().orElseThrow().toString());
        LocalWorkerProcessService service = new LocalWorkerProcessService("", runtimeDirectory.toString(), ".");

        assertThat(service.isRunning(java.util.UUID.randomUUID(), "worker-test")).isTrue();
    }
}
