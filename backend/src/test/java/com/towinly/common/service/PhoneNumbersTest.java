package com.towinly.common.service;

import com.towinly.common.entity.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PhoneNumbersTest {

    private final User montreal = User.builder().phone("+15145550199").build();
    private final User chennai = User.builder().phone("+919876543210").build();

    @ParameterizedTest
    @CsvSource({
            "+1 514-555-0123, +15145550123",
            "(514) 555-0123, +15145550123",
            "5145550123, +15145550123",
            "15145550123, +15145550123",
            "+1 1 514 555 0123, +15145550123",
            "+91 98765 43210, +919876543210",
            "+91 098765 43210, +919876543210",
            "0044 20 7946 0958, +442079460958",
            "919876543210, +919876543210",
    })
    void readsNumbersTheWayPeopleInCanadaTypeThem(String typed, String expected) {
        assertThat(PhoneNumbers.normalise(typed, montreal)).contains(expected);
        assertThat(PhoneNumbers.normalise(typed, null)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"98765 43210", "098765 43210", "+91 98765 43210"})
    void readsAnIndianMobileForSomeoneInIndia(String typed) {
        User byPlace = User.builder().locationLat(new BigDecimal("13.08")).locationLng(new BigDecimal("80.28")).build();
        assertThat(PhoneNumbers.normalise(typed, chennai)).contains("+919876543210");
        assertThat(PhoneNumbers.normalise(typed, byPlace)).contains("+919876543210");
    }

    @ParameterizedTest
    @ValueSource(strings = {"mum", "hello", "123", "911", "+1 514 555", "514 555 0123 x4", "", "+", "12345678901234567890"})
    void refusesWhatNoTextCanReach(String typed) {
        assertThat(PhoneNumbers.normalise(typed, montreal)).isEmpty();
    }

    @Test
    void anAlreadyCleanNumberStaysTheSame() {
        assertThat(PhoneNumbers.normalise("+15145550123", chennai)).contains("+15145550123");
        assertThat(PhoneNumbers.normalise(null, montreal)).isEmpty();
    }

    @Test
    void neverSavesANumberThatCouldBelongToTwoCountries() {
        assertThat(PhoneNumbers.toSave("647 555 0123", null)).isEmpty();
        assertThat(PhoneNumbers.toSave("+1 647 555 0123", null)).contains("+16475550123");
        assertThat(PhoneNumbers.toSave("647 555 0123", montreal)).contains("+16475550123");
        assertThat(PhoneNumbers.toSave("514 555 0123", null)).contains("+15145550123");
        assertThat(PhoneNumbers.toSave("98765 43210", chennai)).contains("+919876543210");
        assertThat(PhoneNumbers.toSave("not a number", null)).isEmpty();
        assertThat(PhoneNumbers.toSave("12", null)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "+44 (0)20 7946 0105, +442079460105",
            "0044 (0)20 7946 0105, +442079460105",
            "+44 020 7946 0105, +442079460105",
            "+33 (0)1 42 68 53 00, +33142685300",
            "+39 06 6982 0105, +390669820105",
            "+31 (0)20 794 0105, +31207940105",
            "+39 (0)6 6982 0105, +390669820105",
    })
    void dropsTheExtraZeroSomeCountriesWrite(String typed, String expected) {
        assertThat(PhoneNumbers.normalise(typed, montreal)).contains(expected);
    }

    @Test
    void asksForTheCountryWhenTheMembersNumberAndPlaceDisagree() {
        User indianNumberInToronto = User.builder().phone("+919876543210")
                .locationLat(new BigDecimal("43.66")).locationLng(new BigDecimal("-79.38")).build();
        User canadianNumberInChennai = User.builder().phone("+14165550199")
                .locationLat(new BigDecimal("13.08")).locationLng(new BigDecimal("80.28")).build();
        for (User between : new User[]{indianNumberInToronto, canadianNumberInChennai}) {
            for (String typed : new String[]{"647 555 0123", "98123 45678", "098123 45678", "44 2345 6789"}) {
                assertThat(PhoneNumbers.toSave(typed, between)).as(typed).isEmpty();
            }
            assertThat(PhoneNumbers.toSave("+1 647 555 0123", between)).contains("+16475550123");
            assertThat(PhoneNumbers.toSave("1 647 555 0123", between)).contains("+16475550123");
            assertThat(PhoneNumbers.toSave("0091 98123 45678", between)).contains("+919812345678");
        }
        User settled = User.builder().phone("+14165550199")
                .locationLat(new BigDecimal("43.66")).locationLng(new BigDecimal("-79.38")).build();
        assertThat(PhoneNumbers.toSave("647 555 0123", settled)).contains("+16475550123");
    }

    @ParameterizedTest
    @ValueSource(strings = {"44 2345 6789", "044 2345 6789", "22 2345 6789"})
    void neverTurnsAnIndianLandlineIntoANorthAmericanNumber(String landline) {
        assertThat(PhoneNumbers.toSave(landline, chennai)).isEmpty();
    }

    @Test
    void aMembersOwnNumberSavedWithoutAPlusStillSaysWhichCountry() {
        User olderMontreal = User.builder().phone("5145550199").build();
        User olderChennai = User.builder().phone("9841012345").build();
        assertThat(PhoneNumbers.toSave("647 555 0123", olderMontreal)).contains("+16475550123");
        assertThat(PhoneNumbers.toSave("98765 43210", olderChennai)).contains("+919876543210");
    }
}
