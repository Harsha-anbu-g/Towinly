package com.towinly.common.service;

import com.towinly.common.persistence.AfterCommit;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Slow calls to other companies: mail, texts, stored files. They start once the save is final and
 * run beside the request, so a company that does not answer never holds a database connection.
 */
@Slf4j
@Component
public class OutsideCalls {

    private static final int THREADS = 4;
    private static final int MAX_WAITING = 500;
    private static final int SECONDS_TO_FINISH = 20;

    private final Executor worker;

    @Autowired
    public OutsideCalls() {
        this(new ThreadPoolExecutor(THREADS, THREADS, 1, TimeUnit.MINUTES,
                new LinkedBlockingQueue<>(MAX_WAITING), work -> {
                    Thread thread = new Thread(work, "outside-call");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    public OutsideCalls(Executor worker) {
        this.worker = worker;
    }

    /** @param what names the call in the log when it fails, without anything about the person */
    public void afterSave(String what, Runnable call) {
        AfterCommit.run(() -> {
            try {
                worker.execute(() -> runAndLog(what, call));
            } catch (RejectedExecutionException full) {
                log.error("{} was dropped because too many calls are waiting", what);
            }
        });
    }

    private static void runAndLog(String what, Runnable call) {
        try {
            call.run();
        } catch (RuntimeException e) {
            log.error("{} failed: {}", what, e.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void finishWaitingCalls() throws InterruptedException {
        if (worker instanceof ExecutorService running) {
            running.shutdown();
            running.awaitTermination(SECONDS_TO_FINISH, TimeUnit.SECONDS);
        }
    }
}
