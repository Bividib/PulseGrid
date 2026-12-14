package com.pulsegrid.worker.executor;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.LogContainerCmd;
import com.github.dockerjava.api.command.PullImageCmd;
import com.github.dockerjava.api.command.RemoveContainerCmd;
import com.github.dockerjava.api.command.StartContainerCmd;
import com.github.dockerjava.api.model.PullResponseItem;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Answers.RETURNS_SELF;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DockerJobExecutorTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void removesStartedContainerWhenLiveLogCaptureCannotStart() throws Exception {
        DockerClient docker = mock(DockerClient.class);
        PullImageCmd pull = mock(PullImageCmd.class);
        @SuppressWarnings("unchecked")
        ResultCallback.Adapter<PullResponseItem> pullResult = mock(ResultCallback.Adapter.class);
        CreateContainerCmd create = mock(CreateContainerCmd.class, RETURNS_SELF);
        CreateContainerResponse created = mock(CreateContainerResponse.class);
        StartContainerCmd start = mock(StartContainerCmd.class);
        LogContainerCmd logs = mock(LogContainerCmd.class, RETURNS_SELF);
        RemoveContainerCmd remove = mock(RemoveContainerCmd.class, RETURNS_SELF);

        when(docker.pullImageCmd("alpine:3.20")).thenReturn(pull);
        when(pull.start()).thenReturn(pullResult);
        when(docker.createContainerCmd("alpine:3.20")).thenReturn(create);
        when(create.exec()).thenReturn(created);
        when(created.getId()).thenReturn("container-1");
        when(docker.startContainerCmd("container-1")).thenReturn(start);
        when(docker.logContainerCmd("container-1")).thenReturn(logs);
        when(logs.exec(any(ResultCallback.class))).thenThrow(new IllegalStateException("log stream failed"));
        when(docker.removeContainerCmd("container-1")).thenReturn(remove);

        DockerJobExecutor executor = new DockerJobExecutor(docker, Clock.systemUTC(), "alpine:3.20");

        assertThatThrownBy(() -> executor.start(command(), paths()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("log stream failed");
        verify(remove).exec();
    }

    private RunAttemptCommand command() {
        return new RunAttemptCommand(
                UUID.randomUUID(), UUID.randomUUID(), 1, UUID.randomUUID(),
                "worker-am-a", "am", 1, "fence", "alpine:3.20", "echo hello",
                Map.of(), 1, 128, 0, 30);
    }

    private AttemptArtifactPaths paths() throws IOException {
        Path stdout = Files.createFile(temporaryDirectory.resolve("stdout.log"));
        Path stderr = Files.createFile(temporaryDirectory.resolve("stderr.log"));
        return new AttemptArtifactPaths(
                temporaryDirectory, stdout, stderr, temporaryDirectory.resolve("metadata.json"),
                temporaryDirectory.resolve("output"));
    }
}
