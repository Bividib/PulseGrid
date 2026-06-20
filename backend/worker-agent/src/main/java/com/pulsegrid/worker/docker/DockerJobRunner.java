package com.pulsegrid.worker.docker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.pulsegrid.common.messaging.commands.RunAttemptCommand;

@Service
public class DockerJobRunner {
    private static final Logger log = LoggerFactory.getLogger(DockerJobRunner.class);

    public void start(RunAttemptCommand command) {
        log.info("Received worker command; Docker execution will be implemented in Milestone 6: {}", command);
    }
}

