package com.towinly.need.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OfferPushLimiterTest {

    @Test
    void oneNotificationADayForEachHelperAndRequest() {
        Clock clock = mock(Clock.class);
        Instant start = Instant.parse("2026-12-23T09:00:00Z");
        when(clock.instant()).thenReturn(start);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        OfferPushLimiter limiter = new OfferPushLimiter(clock);
        UUID helper = UUID.randomUUID();
        UUID need = UUID.randomUUID();

        assertThat(limiter.allows(helper, need)).isTrue();
        assertThat(limiter.allows(helper, need)).isFalse();
        assertThat(limiter.allows(helper, UUID.randomUUID())).isTrue();
        assertThat(limiter.allows(UUID.randomUUID(), need)).isTrue();

        when(clock.instant()).thenReturn(start.plus(Duration.ofHours(23)));
        assertThat(limiter.allows(helper, need)).isFalse();
        when(clock.instant()).thenReturn(start.plus(Duration.ofHours(24)).plusSeconds(1));
        assertThat(limiter.allows(helper, need)).isTrue();
        assertThat(limiter.allows(helper, need)).isFalse();
    }
}
