package com.towinly.assistant.security;

import com.towinly.common.exception.RateLimitException;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.security.ExpiringKeyStore;
import com.towinly.common.security.SweepableRateLimiter;
import com.towinly.common.seed.DemoDataSeeder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Throttles the "Ask AI" help chat, which is public and spends real money per
 * call. Four limits, because each stops a different attack.
 *
 * <p><b>Per-identity, per-minute</b> stops a tight loop from one client.
 * <b>Per-identity, per-hour</b> stops a slow drip that stays under the minute
 * limit — one request every eight seconds all day would otherwise be free rein.
 *
 * <p><b>A whole-service daily ceiling</b> is the one that matters most, and the
 * reason this class exists rather than reusing {@link com.towinly.auth.security.IpRateLimiter}.
 * Per-identity limits are only as good as the identity: an attacker with a pool
 * of cloud IPs, or simply a mobile connection that re-dials for a new address,
 * presents a fresh key each time and never trips a per-key window. The daily
 * ceiling is not keyed on anything the caller controls, so it cannot be dodged
 * that way. It is a spend cap, not a fairness rule — once the day's budget is
 * gone the assistant goes quiet for everyone until the window rolls, which is the
 * correct failure: a silent tortoise costs nothing, an unbounded bill does.
 *
 * <p><b>A quarter of that day for visitors.</b> Signed-out visitors and the public
 * demo accounts can be anybody, so together they may use a quarter of the day. When
 * it is spent only they are refused, and members keep the rest.
 *
 * <p>Signed-in callers are keyed by user id rather than IP, so a household or care
 * home behind one address does not throttle itself — and so an attacker cannot
 * spend a real user's allowance by sharing their network.
 *
 * <p>In-memory; single-instance app — move to Redis if it ever scales out.
 */
@Slf4j
@Component
public class AssistantRateLimiter implements SweepableRateLimiter {

    /** A real person asks a question every few seconds at most; a script does not. */
    private static final int  MAX_PER_MINUTE = 8;
    private static final long MINUTE_SECONDS = 60;

    /** Generous for a long help session, far below what a drip attack needs. */
    private static final int  MAX_PER_HOUR = 60;
    private static final long HOUR_SECONDS = 3600;

    private static final long DAY_SECONDS = 86_400;

    /** Said when a daily ceiling is spent: a silent tortoise costs nothing. */
    private static final String RESTING =
            "The helper is resting just now and can't answer any more questions today. "
            + "Please try again tomorrow, or use the Feedback button and the Towinly team will help.";

    /** Tells the clients "until tomorrow" apart from "wait a moment"; both are a 429. */
    static final String DAY_LIMIT_CODE = "ASK_AI_DAY_LIMIT";

    /** Visitors and demo accounts together get one part in this many of the day. */
    private static final int VISITOR_SHARE = 4;

    private static final class Window {
        int minuteCount;
        Instant minuteResetAt;
        int hourCount;
        Instant hourResetAt;
    }

    private final Clock clock;
    private final ExpiringKeyStore<String, Window> windows;

    /** Whole-service calls per day. Tunable without a redeploy; see application.yml. */
    private final int maxPerDay;

    /**
     * Whole-service tokens per day: the ceiling that tracks the bill. Calls are a
     * proxy; tokens are what OpenAI charges, and a Tamil or French day costs two to
     * four times the tokens of the same day in English. See application.yml.
     */
    private final long maxTokensPerDay;

    /** Read again on every signed-in question; charging uses the last answer, so it can never fail. */
    private final Supplier<? extends Collection<UUID>> demoAccounts;
    private volatile Collection<UUID> demoIds = List.of();

    /** Guarded by {@code dayLock} — a burst of concurrent requests must not overspend. */
    private final Object dayLock = new Object();
    private int dayCount;
    private long dayTokens;
    private int visitorCount;
    private long visitorTokens;
    private Instant dayResetAt;

    // Explicit: the class has test-only constructors, and with more than one
    // candidate Spring falls back to looking for a no-arg constructor and fails to start.
    @Autowired
    public AssistantRateLimiter(@Value("${assistant.max-calls-per-day:2000}") int maxPerDay,
                                @Value("${assistant.max-tokens-per-day:2000000}") long maxTokensPerDay,
                                UserRepository userRepository) {
        this(Clock.systemUTC(), ExpiringKeyStore.DEFAULT_MAX_ENTRIES, maxPerDay, maxTokensPerDay,
                () -> userRepository.findIdsByEmailIn(DemoDataSeeder.DEMO_EMAILS));
    }

    /** For tests about the other limits: no token ceiling in the way. */
    AssistantRateLimiter(Clock clock, int maxEntries, int maxPerDay) {
        this(clock, maxEntries, maxPerDay, Long.MAX_VALUE, List::of);
    }

    AssistantRateLimiter(Clock clock, int maxEntries, int maxPerDay, long maxTokensPerDay,
                         Supplier<? extends Collection<UUID>> demoAccounts) {
        this.clock = clock;
        this.windows = new ExpiringKeyStore<>(w -> w.hourResetAt, clock, maxEntries);
        this.maxPerDay = maxPerDay;
        this.maxTokensPerDay = maxTokensPerDay;
        this.demoAccounts = demoAccounts;
        this.dayResetAt = clock.instant().plusSeconds(DAY_SECONDS);
    }

    /**
     * Counts one chat request against every limit, throwing on the first one it
     * exceeds. {@code userId} is null for logged-out visitors, who are keyed by IP.
     *
     * @param userId   the signed-in user, or null
     * @param clientIp the trusted remote address (never a client-supplied header)
     */
    public void check(UUID userId, String clientIp) {
        checkIdentity(userId != null ? "u:" + userId : "ip:" + clientIp);
        if (userId != null) demoIds = demoAccounts.get();
        checkDailyBudget(isVisitor(userId));
    }

    private boolean isVisitor(UUID userId) {
        return userId == null || demoIds.contains(userId);
    }

    /**
     * The un-dodgeable ceiling. Counted only after the caller's own limits passed, so
     * one refused client cannot use up everybody's day.
     */
    private void checkDailyBudget(boolean visitor) {
        Instant now = clock.instant();
        synchronized (dayLock) {
            rollDayIfOver(now);
            if (dayCount >= maxPerDay) {
                log.warn("Ask AI daily budget of {} calls is spent; refusing until {}", maxPerDay, dayResetAt);
                throw new RateLimitException(RESTING, DAY_LIMIT_CODE);
            }
            if (dayTokens >= maxTokensPerDay) {
                log.warn("Ask AI daily budget of {} tokens is spent; refusing until {}", maxTokensPerDay, dayResetAt);
                throw new RateLimitException(RESTING, DAY_LIMIT_CODE);
            }
            if (visitor) {
                if (visitorCount >= maxPerDay / VISITOR_SHARE || visitorTokens >= maxTokensPerDay / VISITOR_SHARE) {
                    log.warn("Ask AI daily share for visitors and demo accounts is spent; refusing them until {}", dayResetAt);
                    throw new RateLimitException(RESTING, DAY_LIMIT_CODE);
                }
                visitorCount++;
            }
            dayCount++;
        }
    }

    /**
     * Adds a finished answer's tokens to today's spend. Called after the reply is
     * back, because that is when the count is known; the ceiling can therefore
     * overshoot by one answer, never more.
     */
    public void charge(int tokens, UUID userId) {
        if (tokens <= 0) return;
        boolean visitor = isVisitor(userId);
        synchronized (dayLock) {
            rollDayIfOver(clock.instant());
            dayTokens += tokens;
            if (visitor) visitorTokens += tokens;
        }
    }

    /** All daily counters share one window. Call with {@code dayLock} held. */
    private void rollDayIfOver(Instant now) {
        if (dayResetAt.isBefore(now)) {
            dayCount = 0;
            dayTokens = 0;
            visitorCount = 0;
            visitorTokens = 0;
            dayResetAt = now.plusSeconds(DAY_SECONDS);
        }
    }

    private void checkIdentity(String key) {
        Instant now = clock.instant();
        Window w = windows.compute(key, (k, existing) -> {
            if (existing == null) {
                existing = new Window();
                existing.minuteResetAt = now.plusSeconds(MINUTE_SECONDS);
                existing.hourResetAt = now.plusSeconds(HOUR_SECONDS);
            }
            // The store expires entries on the hour window, so only the inner
            // minute window has to roll itself over.
            if (existing.minuteResetAt.isBefore(now)) {
                existing.minuteCount = 0;
                existing.minuteResetAt = now.plusSeconds(MINUTE_SECONDS);
            }
            existing.minuteCount++;
            existing.hourCount++;
            return existing;
        });

        // A null window means the store is at capacity and is not tracking this key
        // (see ExpiringKeyStore#compute) — the request is served rather than blocked,
        // because blocking every untracked key would let a flood of distinct keys lock
        // out real users. The daily ceiling above still bounds the damage.
        if (w == null) {
            return;
        }
        if (w.minuteCount > MAX_PER_MINUTE) {
            throw new RateLimitException(
                    "You're asking faster than I can think! Please wait a moment and ask again.");
        }
        if (w.hourCount > MAX_PER_HOUR) {
            throw new RateLimitException(
                    "That's a lot of questions in one hour. Please take a short break and come back soon.");
        }
    }

    @Override
    public void sweepExpired() {
        windows.sweep();
    }

    /** Identities currently tracked. Visible for tests. */
    int trackedKeys() {
        return windows.size();
    }

    /** Calls charged against today's budget. Visible for tests. */
    int spentToday() {
        synchronized (dayLock) {
            return dayCount;
        }
    }

    /** Tokens charged against today's budget. Visible for tests. */
    long spentTokensToday() {
        synchronized (dayLock) {
            return dayTokens;
        }
    }
}
