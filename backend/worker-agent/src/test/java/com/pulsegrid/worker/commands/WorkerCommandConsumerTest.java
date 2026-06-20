package com.pulsegrid.worker.commands;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.config.WorkerProperties;
import com.pulsegrid.worker.docker.DockerJobRunner;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class WorkerCommandConsumerTest {
    private static final UUID WORKER_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000001");

    private final DockerJobRunner dockerJobRunner = mock(DockerJobRunner.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final WorkerProperties workerProperties = new WorkerProperties(
            WORKER_ID,
            "worker-eu-a",
            "eu",
            2,
            2048,
            null,
            "q.pulsegrid.worker.eu.worker-eu-a",
            "./data/artifacts",
            Map.of("tier", "small")
    );
    private final WorkerCommandConsumer consumer = new WorkerCommandConsumer(
            dockerJobRunner,
            objectMapper,
            workerProperties
    );

    @Test
    void validTypedCommandReachesRunner() throws Exception {
        RunAttemptCommand command = command(WORKER_ID, "worker-eu-a", "eu");

        consumer.handleRunCommand(json(MessageTypes.RUN_ATTEMPT, command));

        verify(dockerJobRunner).start(command);
    }

    @Test
    void wrongEnvelopeTypeIsRejectedBeforeExecution() throws Exception {
        String message = json(MessageTypes.JOB_QUEUED, command(WORKER_ID, "worker-eu-a", "eu"));

        assertThatThrownBy(() -> consumer.handleRunCommand(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Expected message type");
        verifyNoInteractions(dockerJobRunner);
    }

    @Test
    void commandForDifferentWorkerIsRejected() throws Exception {
        UUID otherWorkerId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        String message = json(MessageTypes.RUN_ATTEMPT, command(otherWorkerId, "worker-eu-b", "eu"));

        assertThatThrownBy(() -> consumer.handleRunCommand(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("worker-eu-b")
                .hasMessageContaining("worker-eu-a");
        verifyNoInteractions(dockerJobRunner);
    }

    @Test
    void commandForDifferentRegionIsRejected() throws Exception {
        String message = json(MessageTypes.RUN_ATTEMPT, command(WORKER_ID, "worker-eu-a", "am"));

        assertThatThrownBy(() -> consumer.handleRunCommand(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("am/worker-eu-a")
                .hasMessageContaining("eu/worker-eu-a");
        verifyNoInteractions(dockerJobRunner);
    }

    @Test
    void malformedJsonIsRejectedBeforeExecution() {
        assertThatThrownBy(() -> consumer.handleRunCommand("{not-json"))
                .isInstanceOf(Exception.class);
        verifyNoInteractions(dockerJobRunner);
    }

    private String json(String messageType, RunAttemptCommand command) throws Exception {
        EventEnvelope<RunAttemptCommand> envelope = EventEnvelope.of(
                messageType,
                command.jobId(),
                command
        );
        return objectMapper.writeValueAsString(envelope);
    }

    private RunAttemptCommand command(UUID workerId, String workerName, String region) {
        return new RunAttemptCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                workerId,
                workerName,
                region,
                1,
                "fence-1",
                "python:3.11",
                "python task.py",
                Map.of("MODE", "test"),
                1,
                512,
                null,
                60
        );
    }
}
