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
    private static final long NON_SYNCHRONIZED_ACK_GRACE_MILLIS = 250L;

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
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    scheduleRestart(0L);
                }
            });
            return;
        }

        // Some JMS providers perform the local session commit after the listener returns
        // without exposing Spring transaction synchronization. Give that acknowledgement
        // boundary time to complete before terminating the process, otherwise the restart
        // command is redelivered forever and the operation remains RUNNING.
        scheduleRestart(NON_SYNCHRONIZED_ACK_GRACE_MILLIS);
    }

    private void scheduleRestart(long delayMillis) {
        Thread thread = new Thread(() -> {
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            restartProcess.run();
        }, "pulsegrid-worker-restart");
        thread.setDaemon(false);
        thread.start();
    }
}
