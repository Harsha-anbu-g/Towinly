package com.towinly.common.service;

import com.towinly.common.entity.User;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class MemberDayTest {

    private static final Clock TORONTO_EVENING = at("2026-12-23T01:30:00Z");
    private static final Clock INDIAN_EARLY_MORNING = at("2026-12-22T22:30:00Z");

    @Test
    void anEveningInTorontoIsStillTheDayBeforeOnTheServer() {
        assertThat(MemberDay.today(livingAt("-79.38"), TORONTO_EVENING)).isEqualTo(LocalDate.of(2026, 12, 22));
        assertThat(MemberDay.today(User.builder().phone("+14165550123").build(), TORONTO_EVENING))
                .isEqualTo(LocalDate.of(2026, 12, 22));
    }

    @Test
    void anEarlyMorningInIndiaIsAlreadyTheNextDay() {
        assertThat(MemberDay.today(livingAt("80.28"), INDIAN_EARLY_MORNING)).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(MemberDay.today(User.builder().phone("+919876543210").build(), INDIAN_EARLY_MORNING))
                .isEqualTo(LocalDate.of(2026, 12, 23));
    }

    @Test
    void withNothingToGoOnItIsTheServersDay() {
        assertThat(MemberDay.today(new User(), TORONTO_EVENING)).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(MemberDay.today(null, TORONTO_EVENING)).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(MemberDay.today(livingAt("180"), TORONTO_EVENING)).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(MemberDay.today(livingAt("-180"), TORONTO_EVENING)).isEqualTo(LocalDate.of(2026, 12, 22));
    }

    private static User livingAt(String longitude) {
        return User.builder().locationLng(new BigDecimal(longitude)).build();
    }

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }
}
