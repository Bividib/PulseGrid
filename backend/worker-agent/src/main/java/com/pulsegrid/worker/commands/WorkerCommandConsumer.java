package com.pulsegrid.worker.commands;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.commands.CancelWorkerAttemptCommand;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.config.WorkerProperties;
import com.pulsegrid.worker.executor.WorkerRunCommandService;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class WorkerCommandConsumer {
    private final WorkerRunCommandService runCommandService;
    private final ObjectMapper objectMapper;
    private final WorkerProperties workerProperties;

    public WorkerCommandConsumer(
            WorkerRunCommandService runCommandService,
            ObjectMapper objectMapper,
            WorkerProperties workerProperties
    ) {
        this.runCommandService = runCommandService;
        this.objectMapper = objectMapper;
        this.workerProperties = workerProperties;
    }

    @JmsListener(destination = "${pulsegrid.worker.command-queue}", containerFactory = "jmsListenerContainerFactory")
    public void handleRunCommand(String message) throws Exception {
        EventEnvelope<?> rawEnvelope = objectMapper.readValue(message, EventEnvelope.class);
        switch (rawEnvelope.eventType()) {
            case MessageTypes.RUN_ATTEMPT -> handleRunAttempt(message);
            case MessageTypes.CANCEL_WORKER_ATTEMPT -> handleCancelAttempt(message);
            default -> throw new IllegalArgumentException("Unsupported worker message type: " + rawEnvelope.eventType());
        }
    }

    private void handleRunAttempt(String message) throws Exception {
        var envelopeType = objectMapper.getTypeFactory()
                .constructParametricType(EventEnvelope.class, RunAttemptCommand.class);
        EventEnvelope<RunAttemptCommand> envelope = objectMapper.readValue(message, envelopeType);
        envelope.requireType(MessageTypes.RUN_ATTEMPT);

        RunAttemptCommand command = envelope.payload();
        requireRoutedToThisWorker(command);
        runCommandService.accept(command);
    }

    private void handleCancelAttempt(String message) throws Exception {
        var envelopeType = objectMapper.getTypeFactory()
                .constructParametricType(EventEnvelope.class, CancelWorkerAttemptCommand.class);
        EventEnvelope<CancelWorkerAttemptCommand> envelope = objectMapper.readValue(message, envelopeType);
        envelope.requireType(MessageTypes.CANCEL_WORKER_ATTEMPT);

        CancelWorkerAttemptCommand command = envelope.payload();
        requireRoutedToThisWorker(command);
        runCommandService.cancel(command);
    }

    private void requireRoutedToThisWorker(RunAttemptCommand command) {
        if (!workerProperties.id().equals(command.workerId())
                || !workerProperties.name().equals(command.workerName())
                || !workerProperties.region().equals(command.region())) {
            throw new IllegalArgumentException(
                    "Run command for %s/%s/%s was delivered to %s/%s/%s."
                            .formatted(
                                    command.region(),
                                    command.workerName(),
                                    command.workerId(),
                                    workerProperties.region(),
                                    workerProperties.name(),
                                    workerProperties.id()
                            )
            );
        }
    }

    private void requireRoutedToThisWorker(CancelWorkerAttemptCommand command) {
        if (!workerProperties.id().equals(command.workerId())
                || !workerProperties.name().equals(command.workerName())
                || !workerProperties.region().equals(command.region())) {
            throw new IllegalArgumentException(
                    "Cancel command for %s/%s/%s was delivered to %s/%s/%s."
                            .formatted(
                                    command.region(),
                                    command.workerName(),
                                    command.workerId(),
                                    workerProperties.region(),
                                    workerProperties.name(),
                                    workerProperties.id()
                            )
            );
        }
    }
}

