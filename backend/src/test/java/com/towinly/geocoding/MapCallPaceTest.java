package com.towinly.geocoding;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MapCallPaceTest {

    private final AtomicLong now = new AtomicLong(-5_000);
    private final List<Long> waits = new ArrayList<>();
    private final MapCallPace pace = new MapCallPace(now::get, waits::add);

    @Test
    void callsAreMoreThanASecondApartAndNobodyWaitsLongerThanThreeSeconds() {
        pace.waitForTurn();
        pace.waitForTurn();
        pace.waitForTurn();

        assertThat(waits).containsExactly(1_100L, 2_200L);
        assertThatThrownBy(pace::waitForTurn).isInstanceOf(PlaceSearchUnavailableException.class);
    }

    @Test
    void aRefusedCallTakesNoTurnAndAQuietMomentClearsTheQueue() {
        for (int i = 0; i < 3; i++) pace.waitForTurn();
        for (int i = 0; i < 20; i++) {
            assertThatThrownBy(pace::waitForTurn).isInstanceOf(PlaceSearchUnavailableException.class);
        }
        waits.clear();

        now.addAndGet(3_300);
        pace.waitForTurn();

        assertThat(waits).isEmpty();
    }
}
