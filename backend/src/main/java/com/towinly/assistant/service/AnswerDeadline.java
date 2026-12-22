package com.towinly.assistant.service;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/** A request shares one clock across retrieval, model calls and retries. */
final class AnswerDeadline {
    private final long expires;

    AnswerDeadline(Duration total) {
        expires = System.nanoTime() + total.toNanos();
    }

    boolean expired() {
        return expires - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted();
    }

    <T> Optional<T> await(Supplier<Optional<T>> operation) {
        return await(Duration.ofNanos(expires - System.nanoTime()), operation);
    }

    <T> Optional<T> await(Duration limit, Supplier<Optional<T>> operation) {
        if (expired()) return Optional.empty();
        long wait = Math.min(limit.toNanos(), expires - System.nanoTime());
        if (wait <= 0) return Optional.empty();
        FutureTask<Optional<T>> call = new FutureTask<>(operation::get);
        Thread.startVirtualThread(call);
        try {
            return call.get(wait, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (TimeoutException e) {
            return Optional.empty();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            if (e.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(e.getCause());
        } finally {
            if (!call.isDone()) call.cancel(true);
        }
    }
}
