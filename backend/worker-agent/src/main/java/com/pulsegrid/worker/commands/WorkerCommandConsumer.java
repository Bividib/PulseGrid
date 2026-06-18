package com.pulsegrid.worker.commands;

import com.pulsegrid.worker.docker.DockerJobRunner;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class WorkerCommandConsumer {
    private final DockerJobRunner dockerJobRunner;

    public WorkerCommandConsumer(DockerJobRunner dockerJobRunner) {
        this.dockerJobRunner = dockerJobRunner;
    }

    @JmsListener(destination = "${pulsegrid.worker.command-queue}", containerFactory = "jmsListenerContainerFactory")
    public void handleRunCommand(String message) {
        dockerJobRunner.start(message);
    }
}

