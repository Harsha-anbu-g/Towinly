package com.towinly.common.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class OutsideCallsTest {

    @AfterEach
    void noTransactionLeftBehind() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void theCallLeavesTheRequestThread() throws InterruptedException {
        OutsideCalls calls = new OutsideCalls();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Thread> ranOn = new AtomicReference<>();

        calls.afterSave("a mail", () -> {
            ranOn.set(Thread.currentThread());
            done.countDown();
        });

        assertThat(done.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(ranOn.get()).isNotSameAs(Thread.currentThread());
    }

    @Test
    void nothingIsSentBeforeTheSaveIsFinal() {
        List<String> sent = new ArrayList<>();
        OutsideCalls calls = new OutsideCalls(Runnable::run);
        TransactionSynchronizationManager.initSynchronization();

        calls.afterSave("a mail", () -> sent.add("mail"));
        assertThat(sent).isEmpty();

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(sent).containsExactly("mail");
    }

    @Test
    void aFailingOrRefusedCallNeverReachesTheRequest() {
        OutsideCalls calls = new OutsideCalls(Runnable::run);
        OutsideCalls full = new OutsideCalls(work -> {
            throw new RejectedExecutionException();
        });

        assertThatCode(() -> calls.afterSave("a mail", () -> {
            throw new IllegalStateException("mail company is down");
        })).doesNotThrowAnyException();
        assertThatCode(() -> full.afterSave("a mail", () -> { })).doesNotThrowAnyException();
    }

    @Test
    void waitingCallsAreFinishedWhenTheServerStops() throws InterruptedException {
        OutsideCalls calls = new OutsideCalls();
        List<Integer> sent = java.util.Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < 20; i++) {
            int n = i;
            calls.afterSave("a mail", () -> sent.add(n));
        }

        calls.finishWaitingCalls();

        assertThat(sent).hasSize(20);
    }
}
