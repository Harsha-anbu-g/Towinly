package com.towinly.auth.security;

import com.towinly.common.security.ExpiringKeyStore;
import com.towinly.common.security.SweepableRateLimiter;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * One growing pause per address for the mails anybody can trigger without being logged
 * in, so a stranger cannot fill a member's inbox. Each kind of mail has its own pause: a sign-up
 * somebody makes with a member's address never holds back that member's password reset.
 * The caller stays silent about a pause.
 * In-memory; single-instance app — move to Redis if it ever scales out.
 */
@Component
public class MailPauseLimiter implements SweepableRateLimiter {

    /** How long to wait after the first mail, the second and so on. The last one repeats. */
    private static final List<Duration> PAUSES = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(15), Duration.ofMinutes(30), Duration.ofMinutes(45));
    private static final Duration FORGOTTEN_AFTER = Duration.ofDays(1);
    private static final int LINKS_PER_DAY = 10;

    public static final String RESET = "reset";
    public static final String ALREADY_REGISTERED = "already registered";

    private record Mails(int sent, Instant lastSentAt) {
        Instant nextAllowedAt() {
            return lastSentAt.plus(PAUSES.get(Math.min(sent, PAUSES.size()) - 1));
        }
    }

    private final Clock clock;
    private final ExpiringKeyStore<String, Mails> addresses;
    private final ExpiringKeyStore<String, Mails> linksToday;

    public MailPauseLimiter() {
        this(Clock.systemUTC(), ExpiringKeyStore.DEFAULT_MAX_ENTRIES);
    }

    MailPauseLimiter(Clock clock, int maxEntries) {
        this.clock = clock;
        this.addresses = new ExpiringKeyStore<>(m -> m.lastSentAt().plus(FORGOTTEN_AFTER), clock, maxEntries);
        this.linksToday = new ExpiringKeyStore<>(m -> m.lastSentAt().plus(FORGOTTEN_AFTER), clock, maxEntries);
    }

    /** True when this kind of mail may go to this address now, which also starts its next pause. */
    public boolean mayMail(String kind, String address) {
        return pauseIsOver(kind + ":" + plain(address));
    }

    /** Confirmation links pause one by one, so nobody holds back another person's. All together stop at ten a day. */
    public boolean mayMailLink(String token, String address) {
        if (!pauseIsOver("link:" + token)) return false;
        Instant now = clock.instant();
        boolean[] allowed = {true};
        linksToday.compute(plain(address), (k, today) -> {
            if (today == null) return new Mails(1, now);
            allowed[0] = today.sent() < LINKS_PER_DAY;
            return allowed[0] ? new Mails(today.sent() + 1, today.lastSentAt()) : today;
        });
        return allowed[0];
    }

    private static String plain(String address) {
        return address.trim().toLowerCase(Locale.ROOT);
    }

    private boolean pauseIsOver(String key) {
        Instant now = clock.instant();
        boolean[] allowed = {true};
        addresses.compute(key, (k, earlier) -> {
            if (earlier == null) return new Mails(1, now);
            allowed[0] = !now.isBefore(earlier.nextAllowedAt());
            return allowed[0] ? new Mails(earlier.sent() + 1, now) : earlier;
        });
        return allowed[0];
    }

    @Override
    public void sweepExpired() {
        addresses.sweep();
        linksToday.sweep();
    }
}
