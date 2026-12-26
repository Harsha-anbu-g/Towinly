package com.towinly.auth.security;

import com.towinly.common.support.MutableClock;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MailPauseLimiterTest {

    private static final String ROSE = "rose@example.com";

    private final MutableClock clock = new MutableClock();
    private final MailPauseLimiter limiter = new MailPauseLimiter(clock, 100);

    @Test
    void thePauseGrowsWithEveryMailUpToThreeQuartersOfAnHour() {
        assertThat(limiter.mayMail(MailPauseLimiter.RESET, ROSE)).isTrue();
        for (int minutes : new int[] {1, 5, 15, 30, 45, 45}) {
            clock.advanceSeconds(minutes * 60 - 1);
            assertThat(limiter.mayMail(MailPauseLimiter.RESET, ROSE)).as("just before " + minutes).isFalse();
            clock.advanceSeconds(1);
            assertThat(limiter.mayMail(MailPauseLimiter.RESET, ROSE)).as("after " + minutes).isTrue();
        }
    }

    @Test
    void aQuietDayStartsOver() {
        limiter.mayMail(MailPauseLimiter.RESET, ROSE);
        clock.advanceSeconds(60);
        limiter.mayMail(MailPauseLimiter.RESET, ROSE);
        clock.advanceSeconds(86_401);

        assertThat(limiter.mayMail(MailPauseLimiter.RESET, ROSE)).isTrue();
        clock.advanceSeconds(60);
        assertThat(limiter.mayMail(MailPauseLimiter.RESET, ROSE)).isTrue();
    }

    @Test
    void onePauseCoversEveryWayTheAddressIsTypedAndNobodyElse() {
        limiter.mayMail(MailPauseLimiter.RESET, ROSE);

        assertThat(limiter.mayMail(MailPauseLimiter.RESET, " Rose@Example.COM ")).isFalse();
        assertThat(limiter.mayMail(MailPauseLimiter.RESET, "tom@example.com")).isTrue();
    }

    @Test
    void aSignUpWithSomebodysAddressNeverHoldsBackTheirPasswordReset() {
        for (int i = 0; i < 12; i++) limiter.mayMailLink("token-" + i, ROSE);
        limiter.mayMail(MailPauseLimiter.ALREADY_REGISTERED, ROSE);

        assertThat(limiter.mayMail(MailPauseLimiter.RESET, ROSE)).isTrue();
    }

    @Test
    void eachConfirmationLinkHasItsOwnPauseAndTheAddressADailyLimit() {
        assertThat(limiter.mayMailLink("stranger", ROSE)).isTrue();
        assertThat(limiter.mayMailLink("rose", ROSE)).isTrue();
        assertThat(limiter.mayMailLink("rose", ROSE)).isFalse();
        for (int i = 0; i < 8; i++) assertThat(limiter.mayMailLink("more-" + i, ROSE)).isTrue();

        assertThat(limiter.mayMailLink("one too many", ROSE)).isFalse();
        assertThat(limiter.mayMailLink("one too many", "tom@example.com")).isFalse();
        assertThat(limiter.mayMailLink("toms", "tom@example.com")).isTrue();
        clock.advanceSeconds(86_401);
        assertThat(limiter.mayMailLink("next day", ROSE)).isTrue();
    }
}
