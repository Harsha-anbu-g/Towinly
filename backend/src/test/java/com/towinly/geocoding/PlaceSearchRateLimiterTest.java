package com.towinly.geocoding;

import com.towinly.common.exception.RateLimitException;
import com.towinly.common.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlaceSearchRateLimiterTest {

    private final MutableClock clock = new MutableClock();
    private final PlaceSearchRateLimiter limiter = new PlaceSearchRateLimiter(clock, 100);
    private final UUID me = UUID.randomUUID();

    @Test
    void twentySearchesAMinuteAreAllowedAndTheNextIsRefused() {
        for (int i = 0; i < 20; i++) limiter.checkSearch(me);

        assertThatThrownBy(() -> limiter.checkSearch(me)).isInstanceOf(RateLimitException.class);
        assertThatCode(() -> limiter.checkSearch(UUID.randomUUID())).doesNotThrowAnyException();
        clock.advanceSeconds(61);
        assertThatCode(() -> limiter.checkSearch(me)).doesNotThrowAnyException();
    }

    @Test
    void savingAPositionDoesNotUseUpTheSearches() {
        for (int i = 0; i < 20; i++) limiter.checkPosition(me);

        assertThatThrownBy(() -> limiter.checkPosition(me)).isInstanceOf(RateLimitException.class);
        assertThatCode(() -> limiter.checkSearch(me)).doesNotThrowAnyException();
    }
}
