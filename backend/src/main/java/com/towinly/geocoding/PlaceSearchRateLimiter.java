package com.towinly.geocoding;

import com.towinly.common.exception.RateLimitException;
import com.towinly.common.security.ExpiringKeyStore;
import com.towinly.common.security.SweepableRateLimiter;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Per-user cap on what is asked of the map company, which all members share. Only
 * questions the cache could not answer are counted. Typed places and saved positions
 * have a window each, so saving a place never uses up the searches.
 */
@Component
public class PlaceSearchRateLimiter implements SweepableRateLimiter {

    private static final int  MAX_LOOKUPS    = 20;  // per window, per user
    private static final long WINDOW_SECONDS = 60;

    private record Key(UUID userId, boolean typed) {}

    private static final class Window {
        int count;
        Instant resetAt;
    }

    private final Clock clock;
    private final ExpiringKeyStore<Key, Window> windows;

    public PlaceSearchRateLimiter() {
        this(Clock.systemUTC(), ExpiringKeyStore.DEFAULT_MAX_ENTRIES);
    }

    PlaceSearchRateLimiter(Clock clock, int maxEntries) {
        this.clock = clock;
        this.windows = new ExpiringKeyStore<>(w -> w.resetAt, clock, maxEntries);
    }

    /** Counts one typed place; throws once over the limit. */
    public void checkSearch(UUID userId) {
        check(new Key(userId, true));
    }

    /** Counts one position whose town is looked up; throws once over the limit. */
    public void checkPosition(UUID userId) {
        check(new Key(userId, false));
    }

    private void check(Key key) {
        Instant now = clock.instant();
        int[] count = {0};
        Window tracked = windows.compute(key, (k, existing) -> {
            Window w = existing;
            if (w == null) {
                w = new Window();
                w.resetAt = now.plusSeconds(WINDOW_SECONDS);
            }
            count[0] = ++w.count;
            return w;
        });
        if (tracked == null || count[0] > MAX_LOOKUPS) {
            throw new RateLimitException("Too many requests. Please wait a minute and try again.");
        }
    }

    @Override
    public void sweepExpired() {
        windows.sweep();
    }
}
