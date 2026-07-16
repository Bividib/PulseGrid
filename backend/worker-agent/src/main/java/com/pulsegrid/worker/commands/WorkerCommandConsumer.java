package com.pulsegrid.worker.commands;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.StrictMessageDecoder;
import com.pulsegrid.common.messaging.commands.CancelWorkerAttemptCommand;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.common.messaging.commands.RestartWorkerCommand;
import com.pulsegrid.worker.config.WorkerProperties;
import com.pulsegrid.worker.executor.WorkerRunCommandService;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class WorkerCommandConsumer {
    private final WorkerRunCommandService runCommandService;
    private final StrictMessageDecoder decoder;
    private final WorkerProperties workerProperties;
    private final WorkerRestartService restartService;

    public WorkerCommandConsumer(
            WorkerRunCommandService runCommandService,
            ObjectMapper objectMapper,
            WorkerProperties workerProperties,WorkerRestartService restartService
    ) {
        this.runCommandService = runCommandService;
        this.decoder = new StrictMessageDecoder(objectMapper);
        this.workerProperties = workerProperties;
        this.restartService=restartService;
    }

    @JmsListener(destination = "${pulsegrid.worker.command-queue}", containerFactory = "jmsListenerContainerFactory")
    public void handleRunCommand(String message) throws Exception {
        String messageType = decoder.declaredType(
                message,
                workerProperties.commandQueue(),
                java.util.Set.of(MessageTypes.RUN_ATTEMPT, MessageTypes.CANCEL_WORKER_ATTEMPT,MessageTypes.RESTART_WORKER)
        );
        switch (messageType) {
            case MessageTypes.RUN_ATTEMPT -> handleRunAttempt(message);
            case MessageTypes.CANCEL_WORKER_ATTEMPT -> handleCancelAttempt(message);
            case MessageTypes.RESTART_WORKER -> handleRestart(message);
            default -> throw new IllegalStateException("Decoder returned unsupported worker type: " + messageType);
        }
    }
    private void handleRestart(String message)throws Exception{EventEnvelope<RestartWorkerCommand> envelope=decoder.decode(message,workerProperties.commandQueue(),MessageTypes.RESTART_WORKER,RestartWorkerCommand.class);RestartWorkerCommand command=envelope.payload();if(!workerProperties.id().equals(command.workerId())||!workerProperties.name().equals(command.workerName())||!workerProperties.region().equals(command.region()))throw new IllegalArgumentException("Restart command was routed to a different worker.");restartService.restartAfterAcknowledgement();}

    private void handleRunAttempt(String message) throws Exception {
        EventEnvelope<RunAttemptCommand> envelope = decoder.decode(
                message, workerProperties.commandQueue(), MessageTypes.RUN_ATTEMPT, RunAttemptCommand.class);

        RunAttemptCommand command = envelope.payload();
        requireRoutedToThisWorker(command);
        runCommandService.accept(command);
    }

    private void handleCancelAttempt(String message) throws Exception {
        EventEnvelope<CancelWorkerAttemptCommand> envelope = decoder.decode(
                message,
                workerProperties.commandQueue(),
                MessageTypes.CANCEL_WORKER_ATTEMPT,
                CancelWorkerAttemptCommand.class
        );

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

