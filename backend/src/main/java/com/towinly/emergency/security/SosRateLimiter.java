package com.towinly.emergency.security;

import com.towinly.common.exception.RateLimitException;
import com.towinly.common.security.ExpiringKeyStore;
import com.towinly.common.security.SweepableRateLimiter;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Per-user fixed-window limiter for SOS triggers. Each SOS fans out a real
 * (paid) SMS to every emergency contact, so an authenticated user must not be
 * able to spam it — that burns Twilio credit and harasses the contacts. The
 * limits stay generous because this is an emergency button: one alert per
 * minute, five per hour, and the block messages reassure rather than scold.
 * A press that surely reached nobody uses up none of these, only its own ceiling.
 * In-memory; single-instance app — move to Redis if it ever scales out.
 * Mirrors {@link com.towinly.auth.security.OtpRateLimiter}.
 */
@Component
public class SosRateLimiter implements SweepableRateLimiter {

    private static final int  MAX_REQUESTS     = 5;    // per window, per user
    private static final long WINDOW_SECONDS   = 3600; // 1 hour
    private static final long COOLDOWN_SECONDS = 60;   // minimum gap between alerts
    private static final int  MAX_REACHED_NO_ONE = 20; // per window, per user
    private static final long LONGEST_SEND_SECONDS = 300;

    private static final class Window {
        int count;
        Instant resetAt;
        Instant lastRequestAt;
        boolean sending;
        int reachedNoOne;

        boolean isSending(Instant now) {
            return sending && lastRequestAt.plusSeconds(LONGEST_SEND_SECONDS).isAfter(now);
        }

        Instant matterUntil() {
            if (lastRequestAt == null) return resetAt;
            Instant heldUntil = lastRequestAt.plusSeconds(sending ? LONGEST_SEND_SECONDS : COOLDOWN_SECONDS);
            return heldUntil.isAfter(resetAt) ? heldUntil : resetAt;
        }
    }

    private final Clock clock;
    private final ExpiringKeyStore<UUID, Window> windows;

    public SosRateLimiter() {
        this(Clock.systemUTC());
    }

    SosRateLimiter(Clock clock) {
        this(clock, ExpiringKeyStore.DEFAULT_MAX_ENTRIES);
    }

    SosRateLimiter(Clock clock, int maxEntries) {
        this.clock = clock;
        this.windows = new ExpiringKeyStore<>(Window::matterUntil, clock, maxEntries);
    }

    /**
     * Lets this SOS start, or throws. A press that is refused is not counted. Every press let
     * through must end in {@link #sent}, {@link #mayHaveArrived} or {@link #reachedNoOne}.
     */
    public void check(UUID userId) {
        Instant now = clock.instant();
        // At capacity the store does not track this user (see ExpiringKeyStore#compute), and
        // the press goes through: an emergency alert is never withheld for that.
        windows.compute(userId, (k, existing) -> {
            if (existing == null) existing = new Window();
            if (existing.resetAt == null || existing.resetAt.isBefore(now)) {
                existing.resetAt = now.plusSeconds(WINDOW_SECONDS);
                existing.count = 0;
                existing.reachedNoOne = 0;
            }
            if (existing.isSending(now)) {
                throw new RateLimitException(
                        "Your SOS is still being sent. If no one calls you back, please call them or your local emergency number.");
            }
            if (existing.lastRequestAt != null
                    && existing.lastRequestAt.plusSeconds(COOLDOWN_SECONDS).isAfter(now)) {
                // Says only what the server knows: an alert went out. Whether anyone
                // is coming is not something it can promise.
                throw new RateLimitException(
                        "Your alert was already sent. If no one has called you back, please call them or your local emergency number.");
            }
            if (existing.count >= MAX_REQUESTS) {
                throw new RateLimitException(
                        "You have sent several alerts this hour. Please call your emergency contact directly.");
            }
            if (existing.reachedNoOne >= MAX_REACHED_NO_ONE) {
                throw new RateLimitException(
                        "You have pressed SOS many times. Please call your local emergency number.");
            }
            existing.count++;
            existing.lastRequestAt = now;
            existing.sending = true;
            return existing;
        });
    }

    /** The alert went out to someone. */
    public void sent(UUID userId) {
        windows.compute(userId, (k, existing) -> {
            if (existing != null) existing.sending = false;
            return existing;
        });
    }

    /**
     * Nobody knows whether the last alert arrived, so the next press goes through
     * at once. Its texts may have gone out, so it still counts towards the hour.
     */
    public void mayHaveArrived(UUID userId) {
        windows.compute(userId, (k, existing) -> {
            if (existing != null) {
                existing.sending = false;
                existing.lastRequestAt = null;
            }
            return existing;
        });
    }

    /**
     * The last alert reached no one, so the next press goes through instead of
     * being told it was "already sent", and it does not use up the hour.
     */
    public void reachedNoOne(UUID userId) {
        windows.compute(userId, (k, existing) -> {
            if (existing != null) {
                existing.sending = false;
                existing.lastRequestAt = null;
                existing.count = Math.max(0, existing.count - 1);
                existing.reachedNoOne++;
            }
            return existing;
        });
    }

    @Override
    public void sweepExpired() {
        windows.sweep();
    }

    /** Users currently tracked. Visible for tests. */
    int trackedKeys() {
        return windows.size();
    }
}
