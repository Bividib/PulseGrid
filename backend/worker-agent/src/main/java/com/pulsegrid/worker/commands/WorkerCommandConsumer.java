package com.pulsegrid.worker.commands;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.config.WorkerProperties;
import com.pulsegrid.worker.docker.DockerJobRunner;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class WorkerCommandConsumer {
    private final DockerJobRunner dockerJobRunner;
    private final ObjectMapper objectMapper;
    private final WorkerProperties workerProperties;

    public WorkerCommandConsumer(
            DockerJobRunner dockerJobRunner,
            ObjectMapper objectMapper,
            WorkerProperties workerProperties
    ) {
        this.dockerJobRunner = dockerJobRunner;
        this.objectMapper = objectMapper;
        this.workerProperties = workerProperties;
    }

    @JmsListener(destination = "${pulsegrid.worker.command-queue}", containerFactory = "jmsListenerContainerFactory")
    public void handleRunCommand(String message) throws Exception {
        var envelopeType = objectMapper.getTypeFactory()
                .constructParametricType(EventEnvelope.class, RunAttemptCommand.class);
        EventEnvelope<RunAttemptCommand> envelope = objectMapper.readValue(message, envelopeType);
        envelope.requireType(MessageTypes.RUN_ATTEMPT);

        RunAttemptCommand command = envelope.payload();
        requireRoutedToThisWorker(command);
        dockerJobRunner.start(command);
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
}

