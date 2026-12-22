package com.towinly.emergency.security;

import com.towinly.common.security.ExpiringKeyStore;
import com.towinly.common.security.SweepableRateLimiter;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * How many times a day one elder's news (a first meeting, a planned reunion) may text their
 * emergency contacts. SOS and quiet-days texts are never counted here.
 */
@Component
public class NoticeTextLimiter implements SweepableRateLimiter {

    static final int MAX_PER_DAY = 3;
    private static final long DAY_SECONDS = 86_400;

    private record Window(int count, Instant resetAt) {}

    private final Clock clock;
    private final ExpiringKeyStore<UUID, Window> windows;

    public NoticeTextLimiter() {
        this(Clock.systemUTC());
    }

    NoticeTextLimiter(Clock clock) {
        this.clock = clock;
        this.windows = new ExpiringKeyStore<>(Window::resetAt, clock, ExpiringKeyStore.DEFAULT_MAX_ENTRIES);
    }

    /** Counts one notice and says whether it may be texted. */
    public boolean allow(UUID elderId) {
        Instant now = clock.instant();
        Window w = windows.compute(elderId, (k, old) -> old == null || old.resetAt().isBefore(now)
                ? new Window(1, now.plusSeconds(DAY_SECONDS))
                : new Window(old.count() + 1, old.resetAt()));
        return w == null || w.count() <= MAX_PER_DAY;
    }

    @Override
    public void sweepExpired() {
        windows.sweep();
    }
}
