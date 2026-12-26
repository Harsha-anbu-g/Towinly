package com.towinly.need.service;

import com.towinly.common.security.ExpiringKeyStore;
import com.towinly.common.security.SweepableRateLimiter;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * One notification a day for each helper and request. Taking an offer back and making it
 * again is allowed as often as a helper likes; it must not ring the elder's phone each time.
 *
 * <p>In-memory, single-instance app — same trade as {@code LoginRateLimiter}.
 */
@Component
public class OfferPushLimiter implements SweepableRateLimiter {

    private static final Duration WINDOW = Duration.ofHours(24);

    private record Offer(UUID helperId, UUID needId) {}

    private final Clock clock;
    private final ExpiringKeyStore<Offer, Instant> quietUntil;

    public OfferPushLimiter() {
        this(Clock.systemUTC());
    }

    OfferPushLimiter(Clock clock) {
        this.clock = clock;
        this.quietUntil = new ExpiringKeyStore<>(until -> until, clock);
    }

    /** True when this offer may ring the elder's phone, and then not again for a day. */
    public boolean allows(UUID helperId, UUID needId) {
        Offer offer = new Offer(helperId, needId);
        if (quietUntil.get(offer) != null) return false;
        quietUntil.compute(offer, (key, until) -> clock.instant().plus(WINDOW));
        return true;
    }

    @Override
    public void sweepExpired() {
        quietUntil.sweep();
    }
}
