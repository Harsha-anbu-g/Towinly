package com.towinly.common.persistence;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class AfterCommit {

    private AfterCommit() {
    }

    public static void run(Runnable work) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            work.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            private boolean started;

            @Override
            public void afterCommit() {
                started = true;
                work.run();
            }

            /** Work added by other after-commit work comes too late for afterCommit, but not for this. */
            @Override
            public void afterCompletion(int status) {
                if (!started && status == STATUS_COMMITTED) work.run();
            }
        });
    }
}
