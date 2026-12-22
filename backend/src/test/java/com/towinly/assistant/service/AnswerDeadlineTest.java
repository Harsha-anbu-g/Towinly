package com.towinly.assistant.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class AnswerDeadlineTest {
    @Test
    void slowGuideLeavesTimeForTheCoreAnswer() throws Exception {
        AnswerDeadline budget = new AnswerDeadline(Duration.ofSeconds(5));
        CountDownLatch interrupted = new CountDownLatch(1);
        assertThat(budget.await(Duration.ofMillis(100), () -> stall(interrupted))).isEmpty();
        assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(budget.await(() -> Optional.of("answer"))).contains("answer");
    }

    @Test
    void secondCallCannotStartAfterTheFirstUsesUpTheBudget() {
        AnswerDeadline budget = new AnswerDeadline(Duration.ofMillis(100));
        assertThat(budget.await(() -> stall(new CountDownLatch(1)))).isEmpty();
        assertThat(budget.<String>await(() -> fail("second call must not run"))).isEmpty();
    }

    private Optional<String> stall(CountDownLatch interrupted) {
        try {
            Thread.sleep(5000);
        } catch (InterruptedException e) {
            interrupted.countDown();
            Thread.currentThread().interrupt();
        }
        return Optional.empty();
    }
}
