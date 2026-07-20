package com.pulsegrid.worker.commands;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.commands.CancelWorkerAttemptCommand;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.common.messaging.commands.RestartWorkerCommand;
import com.pulsegrid.worker.config.WorkerProperties;
import com.pulsegrid.worker.executor.WorkerRunCommandService;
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

    private final WorkerRunCommandService runCommandService = mock(WorkerRunCommandService.class);
    private final WorkerRestartService restartService = mock(WorkerRestartService.class);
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
            runCommandService,
            objectMapper,
            workerProperties,
            restartService
    );

    @Test
    void validTypedCommandReachesRunner() throws Exception {
        RunAttemptCommand command = command(WORKER_ID, "worker-eu-a", "eu");

        consumer.handleRunCommand(json(MessageTypes.RUN_ATTEMPT, command));

        verify(runCommandService).accept(command);
    }

    @Test
    void wrongEnvelopeTypeIsRejectedBeforeExecution() throws Exception {
        String message = json(MessageTypes.JOB_QUEUED, command(WORKER_ID, "worker-eu-a", "eu"));

        assertThatThrownBy(() -> consumer.handleRunCommand(message))
                .isInstanceOf(com.pulsegrid.common.messaging.MessageDecodingException.class)
                .extracting(exception -> ((com.pulsegrid.common.messaging.MessageDecodingException) exception).failure())
                .isEqualTo(com.pulsegrid.common.messaging.MessageDecodeFailure.UNSUPPORTED_TYPE);
        verifyNoInteractions(runCommandService);
    }

    @Test
    void missingEnvelopeMetadataIsRejectedBeforeExecution() throws Exception {
        String message = json(MessageTypes.RUN_ATTEMPT, command(WORKER_ID, "worker-eu-a", "eu"))
                .replaceFirst("\"eventId\":\"[^\"]+\",", "");

        assertThatThrownBy(() -> consumer.handleRunCommand(message))
                .isInstanceOf(com.pulsegrid.common.messaging.MessageDecodingException.class)
                .extracting(exception -> ((com.pulsegrid.common.messaging.MessageDecodingException) exception).failure())
                .isEqualTo(com.pulsegrid.common.messaging.MessageDecodeFailure.MISSING_ENVELOPE_FIELDS);
        verifyNoInteractions(runCommandService);
    }

    @Test
    void unsupportedEnvelopeVersionIsRejectedBeforeExecution() throws Exception {
        String message = json(MessageTypes.RUN_ATTEMPT, command(WORKER_ID, "worker-eu-a", "eu"))
                .replace("\"version\":\"v1\"", "\"version\":\"v2\"");

        assertThatThrownBy(() -> consumer.handleRunCommand(message))
                .isInstanceOf(com.pulsegrid.common.messaging.MessageDecodingException.class)
                .extracting(exception -> ((com.pulsegrid.common.messaging.MessageDecodingException) exception).failure())
                .isEqualTo(com.pulsegrid.common.messaging.MessageDecodeFailure.UNSUPPORTED_VERSION);
        verifyNoInteractions(runCommandService);
    }

    @Test
    void validCancelCommandReachesRunner() throws Exception {
        CancelWorkerAttemptCommand command = cancelCommand(WORKER_ID, "worker-eu-a", "eu");

        consumer.handleRunCommand(json(MessageTypes.CANCEL_WORKER_ATTEMPT, command));

        verify(runCommandService).cancel(command);
    }

    @Test
    void validRestartCommandRequestsProcessRestart() throws Exception {
        RestartWorkerCommand command = new RestartWorkerCommand(
                WORKER_ID, "worker-eu-a", "eu", UUID.randomUUID());

        consumer.handleRunCommand(json(MessageTypes.RESTART_WORKER, command));

        verify(restartService).restartAfterAcknowledgement();
        verifyNoInteractions(runCommandService);
    }

    @Test
    void commandForDifferentWorkerIsRejected() throws Exception {
        UUID otherWorkerId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        String message = json(MessageTypes.RUN_ATTEMPT, command(otherWorkerId, "worker-eu-b", "eu"));

        assertThatThrownBy(() -> consumer.handleRunCommand(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("worker-eu-b")
                .hasMessageContaining("worker-eu-a");
        verifyNoInteractions(runCommandService);
    }

    @Test
    void commandForDifferentRegionIsRejected() throws Exception {
        String message = json(MessageTypes.RUN_ATTEMPT, command(WORKER_ID, "worker-eu-a", "am"));

        assertThatThrownBy(() -> consumer.handleRunCommand(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("am/worker-eu-a")
                .hasMessageContaining("eu/worker-eu-a");
        verifyNoInteractions(runCommandService);
    }

    @Test
    void malformedJsonIsRejectedBeforeExecution() {
        assertThatThrownBy(() -> consumer.handleRunCommand("{not-json"))
                .isInstanceOf(Exception.class);
        verifyNoInteractions(runCommandService);
    }

    private String json(String messageType, Object command) throws Exception {
        EventEnvelope<Object> envelope = EventEnvelope.of(
                messageType,
                correlationId(command),
                command
        );
        return objectMapper.writeValueAsString(envelope);
    }

    private UUID correlationId(Object command) {
        if (command instanceof RunAttemptCommand runCommand) {
            return runCommand.jobId();
        }
        if (command instanceof CancelWorkerAttemptCommand cancelCommand) {
            return cancelCommand.jobId();
        }
        return UUID.randomUUID();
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

    private CancelWorkerAttemptCommand cancelCommand(UUID workerId, String workerName, String region) {
        return new CancelWorkerAttemptCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                workerId,
                workerName,
                region,
                1,
                "fence-1",
                "user requested cancellation",
                java.time.Instant.parse("2026-06-20T12:00:00Z")
        );
    }
}
