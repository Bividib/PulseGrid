package com.pulsegrid.worker.commands;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class WorkerRestartService {
    public static final int RESTART_EXIT_CODE = 42;

    private final Runnable restartProcess;

    @Autowired
    public WorkerRestartService(ConfigurableApplicationContext context) {
        this(() -> {
            SpringApplication.exit(context, () -> RESTART_EXIT_CODE);
            System.exit(RESTART_EXIT_CODE);
        });
    }

    WorkerRestartService(Runnable restartProcess) {
        this.restartProcess = restartProcess;
    }

    public void restartAfterAcknowledgement() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Worker restart requires an active JMS transaction.");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                Thread thread = new Thread(restartProcess, "pulsegrid-worker-restart");
                thread.setDaemon(false);
                thread.start();
            }
        });
    }
}
