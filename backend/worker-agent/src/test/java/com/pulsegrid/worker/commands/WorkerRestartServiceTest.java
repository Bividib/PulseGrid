package com.pulsegrid.worker.commands;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkerRestartServiceTest {
    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void restartRunsOnlyAfterTheJmsTransactionCommits() throws Exception {
        CountDownLatch restarted = new CountDownLatch(1);
        WorkerRestartService service = new WorkerRestartService(restarted::countDown);
        TransactionSynchronizationManager.initSynchronization();

        service.restartAfterAcknowledgement();

        assertThat(restarted.getCount()).isEqualTo(1);
        TransactionSynchronization synchronization =
                TransactionSynchronizationManager.getSynchronizations().getFirst();
        synchronization.afterCommit();
        assertThat(restarted.await(2, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void restartIsRejectedWithoutATransactionalAcknowledgementBoundary() {
        WorkerRestartService service = new WorkerRestartService(() -> {});

        assertThatThrownBy(service::restartAfterAcknowledgement)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("active JMS transaction");
    }
}
