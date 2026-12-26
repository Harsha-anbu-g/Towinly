package com.towinly.geocoding;

import org.springframework.stereotype.Component;

import java.util.function.LongSupplier;

/**
 * Keeps the whole server's calls to the map company at least a second apart, which is its
 * public rule for everybody. A caller waits for a turn, or is refused at once when the turn
 * is more than three seconds away.
 */
@Component
public class MapCallPace {

    /** A little over a second, so two calls never arrive closer together than the rule allows. */
    static final long GAP_MS = 1_100;
    static final long MAX_WAIT_MS = 3_000;

    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final LongSupplier nowMs;
    private final Sleeper sleeper;
    private long nextTurnMs;

    public MapCallPace() {
        this(() -> System.nanoTime() / 1_000_000, Thread::sleep);
    }

    MapCallPace(LongSupplier nowMs, Sleeper sleeper) {
        this.nowMs = nowMs;
        this.sleeper = sleeper;
        this.nextTurnMs = nowMs.getAsLong();
    }

    /** Must not be called while a database connection is held. */
    void waitForTurn() {
        long wait = takeTurn();
        if (wait == 0) return;
        try {
            sleeper.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PlaceSearchUnavailableException();
        }
    }

    private synchronized long takeTurn() {
        long now = nowMs.getAsLong();
        long turn = Math.max(now, nextTurnMs);
        if (turn - now > MAX_WAIT_MS) throw new PlaceSearchUnavailableException();
        nextTurnMs = turn + GAP_MS;
        return turn - now;
    }
}
