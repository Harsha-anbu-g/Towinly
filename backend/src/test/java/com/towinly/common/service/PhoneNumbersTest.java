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
        for (String typed : new String[]{"514 555 0123", "44 2345 1211", "55 1234 5678"}) {
            assertThat(PhoneNumbers.toSave(typed, null)).as(typed).isEmpty();
        }
        assertThat(PhoneNumbers.toSave("1 514 555 0123", null)).contains("+15145550123");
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
    void neverReadsANumberInMexicoAsCanadian() {
        User mexicoCity = User.builder().locationLat(new BigDecimal("19.43")).locationLng(new BigDecimal("-99.13")).build();
        User miami = User.builder().locationLat(new BigDecimal("25.76")).locationLng(new BigDecimal("-80.19")).build();
        User honolulu = User.builder().locationLat(new BigDecimal("21.31")).locationLng(new BigDecimal("-157.86")).build();

        assertThat(PhoneNumbers.toSave("55 1234 5678", mexicoCity)).isEmpty();
        assertThat(PhoneNumbers.toSave("305 555 0123", miami)).contains("+13055550123");
        assertThat(PhoneNumbers.toSave("808 555 0123", honolulu)).contains("+18085550123");
    }

    @Test
    void aGuessedCountryIsNotAKnownOne() {
        assertThat(PhoneNumbers.countryIsKnown("44 2345 1211", null)).isFalse();
        assertThat(PhoneNumbers.countryIsKnown("+1 514 555 0123", null)).isTrue();
        assertThat(PhoneNumbers.countryIsKnown("514 555 0123", montreal)).isTrue();
        assertThat(PhoneNumbers.countryIsKnown(null, null)).isFalse();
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

    @Test
    void asksForTheCountryCodeWhenTheMemberLivesSomewhereElse() {
        User london = User.builder().phone("+442079460105").build();
        User sydney = User.builder().locationLat(new BigDecimal("-33.86")).locationLng(new BigDecimal("151.20")).build();
        for (User abroad : new User[]{london, sydney}) {
            assertThat(PhoneNumbers.toSave("647 555 0123", abroad)).isEmpty();
            assertThat(PhoneNumbers.toSave("98765 43210", abroad)).isEmpty();
            assertThat(PhoneNumbers.toSave("+44 20 7946 0958", abroad)).contains("+442079460958");
        }
    }

    @Test
    void knowsEveryWayANumberMayHaveBeenStored() {
        assertThat(PhoneNumbers.storedForms("+15145550123")).contains("+15145550123", "15145550123", "5145550123");
        assertThat(PhoneNumbers.storedForms("+919876543210"))
                .contains("+919876543210", "919876543210", "9876543210", "09876543210");
        assertThat(PhoneNumbers.storedForms("+447700900123"))
                .contains("+447700900123", "00447700900123", "447700900123")
                .doesNotContain("7700900123", "07700900123");
    }

    @Test
    void aSavedNumberWithItsCountryIsAlwaysTriedByText() {
        assertThat(PhoneNumbers.toText("+15551110001", null)).contains("+15551110001");
        assertThat(PhoneNumbers.toText("647 555 0123", montreal)).contains("+16475550123");
        assertThat(PhoneNumbers.toText("647 555 0123", null)).isEmpty();
        assertThat(PhoneNumbers.toText(null, null)).isEmpty();
    }

    @Test
    void olderSpellingsOfANumberAreFound() {
        assertThat(PhoneNumbers.storedForms("+919876543212")).contains("00919876543212", "+9109876543212", "09876543212");
        assertThat(PhoneNumbers.storedForms("+16475557526")).contains("0016475557526", "01116475557526");
        assertThat(PhoneNumbers.storedForms("+6475557524")).doesNotContain("6475557524");
    }

    @Test
    void anOldContactThatFitsOneCountryIsStillTexted() {
        assertThat(PhoneNumbers.toText("514 555 0123", null)).contains("+15145550123");
        assertThat(PhoneNumbers.toText("647 555 0123", null)).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "Tijuana, 32.51, -117.04", "Rosarito, 32.33, -117.06", "Ensenada, 31.87, -116.60", "Tecate, 32.57, -116.63",
            "Mexicali, 32.62, -115.45", "San Luis Rio Colorado, 32.46, -114.77", "Sonoyta, 31.86, -112.85",
            "Nogales, 31.30, -110.94", "Agua Prieta, 31.32, -109.55", "Hermosillo, 29.07, -110.96", "La Paz, 24.14, -110.31",
            "Ciudad Juarez, 31.69, -106.42", "Chihuahua, 28.63, -106.08", "Ojinaga, 29.56, -104.41",
            "Ciudad Acuna, 29.32, -100.93", "Piedras Negras, 28.70, -100.52", "Nuevo Laredo, 27.48, -99.52",
            "Reynosa, 26.09, -98.28", "Matamoros, 25.87, -97.50", "Monterrey, 25.67, -100.31", "Mexico City, 19.43, -99.13",
            "Cancun, 21.16, -86.85", "Havana, 23.11, -82.37", "Varadero, 23.15, -81.25", "Port-au-Prince, 18.54, -72.34",
            "Santo Domingo, 18.49, -69.93", "Kingston, 17.97, -76.79", "Nassau, 25.05, -77.35", "Freeport, 26.53, -78.70",
            "Bimini, 25.73, -79.27", "Hamilton Bermuda, 32.29, -64.78", "Bridgetown, 13.10, -59.61",
            "Guatemala City, 14.63, -90.51", "Nuuk, 64.18, -51.72", "Sisimiut, 66.94, -53.67", "Upernavik, 72.79, -56.15",
            "San Diego, 32.72, -117.16", "El Paso, 31.76, -106.49", "Yuma, 32.69, -114.63", "Laredo, 27.53, -99.48",
            "McAllen, 26.20, -98.23", "Brownsville, 25.93, -97.48", "Nogales Arizona, 31.34, -110.94",
    })
    void asksForTheCountryWhereThePlaceIsNotSurelyCanadaOrTheUs(String city, BigDecimal lat, BigDecimal lng) {
        User there = User.builder().locationLat(lat).locationLng(lng).build();
        User withAnOldNumber = User.builder().phone("5512345678").locationLat(lat).locationLng(lng).build();
        for (User elder : new User[]{there, withAnOldNumber}) {
            for (String typed : new String[]{"664 634 5678", "551 234 5678"}) {
                assertThat(PhoneNumbers.toSave(typed, elder)).isEmpty();
                assertThat(PhoneNumbers.toText(typed, elder)).isEmpty();
                assertThat(PhoneNumbers.countryIsKnown(typed, elder)).isFalse();
            }
            assertThat(PhoneNumbers.toText("+526646345678", elder)).contains("+526646345678");
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "Montreal, 45.50, -73.57", "Toronto, 43.66, -79.38", "Vancouver, 49.28, -123.12", "St Johns, 47.56, -52.71",
            "Halifax, 44.65, -63.58", "Iqaluit, 63.75, -68.52", "Yellowknife, 62.45, -114.37", "Whitehorse, 60.72, -135.06",
            "Anchorage, 61.22, -149.90", "Juneau, 58.30, -134.42", "Nome, 64.50, -165.41", "Honolulu, 21.31, -157.86",
            "Hilo, 19.71, -155.09", "Los Angeles, 34.05, -118.24", "Oceanside, 33.20, -117.38", "Escondido, 33.12, -117.08",
            "Phoenix, 33.45, -112.07", "Tucson, 32.22, -110.97", "Las Cruces, 32.31, -106.78", "Alpine, 30.36, -103.66",
            "San Antonio, 29.42, -98.49", "Uvalde, 29.21, -99.79", "Corpus Christi, 27.80, -97.40", "Houston, 29.76, -95.37",
            "New Orleans, 29.95, -90.07", "Tampa, 27.95, -82.46", "Miami, 25.76, -80.19", "Miami Beach, 25.79, -80.13",
            "Palm Beach, 26.71, -80.04", "Key West, 24.56, -81.78", "Charleston, 32.78, -79.93", "New York, 40.71, -74.01",
    })
    void readsALocalNumberWhereThePlaceIsClearlyCanadaOrTheUs(String city, BigDecimal lat, BigDecimal lng) {
        User there = User.builder().locationLat(lat).locationLng(lng).build();

        assertThat(PhoneNumbers.toSave("647 555 0123", there)).contains("+16475550123");
        assertThat(PhoneNumbers.toText("647 555 0123", there)).contains("+16475550123");
    }

    @Test
    void anOldNumberIsNeverGuessedAsCanadianForSomeoneWhoLivesElsewhere() {
        User london = User.builder().phone("+442079460105").build();
        User sydney = User.builder().locationLat(new BigDecimal("-33.86")).locationLng(new BigDecimal("151.20")).build();
        for (User abroad : new User[]{london, sydney}) {
            assertThat(PhoneNumbers.toText("514 555 0123", abroad)).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource({
            "Chennai, 13.08, 80.28", "Mumbai, 19.08, 72.88", "Delhi, 28.61, 77.21", "Kolkata, 22.57, 88.36", "Kochi, 9.93, 76.27",
            "Thiruvananthapuram, 8.52, 76.94", "Madurai, 9.93, 78.12", "Srinagar, 34.08, 74.80", "Jammu, 32.73, 74.87",
            "Amritsar, 31.63, 74.87", "Jaisalmer, 26.91, 70.92", "Bhuj, 23.24, 69.67", "Dehradun, 30.32, 78.03",
            "Lucknow, 26.85, 80.95", "Patna, 25.59, 85.14", "Siliguri, 26.72, 88.43", "Gangtok, 27.33, 88.61", "Guwahati, 26.14, 91.74",
            "Shillong, 25.57, 91.88", "Aizawl, 23.73, 92.72", "Imphal, 24.80, 93.94", "Kohima, 25.67, 94.11",
            "Itanagar, 27.08, 93.61", "Port Blair, 11.62, 92.73", "Kavaratti, 10.57, 72.64", "Leh, 34.15, 77.58",
    })
    void aPlaceInIndiaReadsTenDigitsAsIndian(String town, String lat, String lng) {
        assertThat(PhoneNumbers.toSave("98765 43210", at(lat, lng))).as(town).contains("+919876543210");
    }

    @ParameterizedTest
    @CsvSource({
            "Colombo, 6.93, 79.86", "Jaffna, 9.66, 80.02", "Mannar, 8.98, 79.91", "Dhaka, 23.81, 90.41", "Chittagong, 22.36, 91.78",
            "Rajshahi, 24.37, 88.60", "Khulna, 22.82, 89.55", "Sylhet, 24.90, 91.87", "Kathmandu, 27.72, 85.32", "Biratnagar, 26.45, 87.27",
            "Birgunj, 27.01, 84.87", "Nepalgunj, 28.05, 81.62", "Lahore, 31.55, 74.34", "Karachi, 24.86, 67.00", "Sialkot, 32.49, 74.53",
            "Islamabad, 33.68, 73.05", "Bahawalpur, 29.40, 71.68", "Thimphu, 27.47, 89.64", "Yangon, 16.87, 96.20", "Lhasa, 29.65, 91.10",
    })
    void aNeighbourOfIndiaIsAskedForTheCountry(String town, String lat, String lng) {
        assertThat(PhoneNumbers.toSave("98765 43210", at(lat, lng))).as(town).isEmpty();
    }

    @Test
    void readsANumberTheWayItIsDialledAbroadFromAmerica() {
        assertThat(PhoneNumbers.toSave("011 44 20 7946 0105", montreal)).contains("+442079460105");
        assertThat(PhoneNumbers.toSave("011 44 (0)20 7946 0105", null)).contains("+442079460105");
        assertThat(PhoneNumbers.toSave("011 91 98765 43210", montreal)).contains("+919876543210");
        assertThat(PhoneNumbers.toSave("011 2345 6789", chennai)).isEmpty();
        assertThat(PhoneNumbers.toSave("011 2345 6789", null)).isEmpty();
    }

    private static User at(String lat, String lng) {
        return User.builder().locationLat(new BigDecimal(lat)).locationLng(new BigDecimal(lng)).build();
    }

    @ParameterizedTest
    @CsvSource({
            "+442079460105, +44 (0)20 7946 0105", "+442079460105, +44 020 7946 0105", "+442079460105, 0044 (0)20 7946 0105",
            "+442079460105, 020 7946 0105", "+442079460105, 011 44 20 7946 0105", "+442079460105, 44 20 7946 0105",
            "+61412345678, +61 0412 345 678", "+61412345678, 0412 345 678", "+61412345678, 412 345 678",
            "+6475557524, +64 075557524", "+6475557524, 07 555 7524", "+31207940105, +31 020 794 0105",
            "+919876543212, 011 91 98765 43212", "+919876543212, 098765 43212", "+919876543212, 98765 43212",
            "+16475557526, 647 555 7526", "+16475557526, 1 647 555 7526", "+16475557526, 011 1 647 555 7526",
            "+390669820105, 06 6982 0105", "+390669820105, 0039 06 6982 0105", "+353861234567, 086 123 4567",
    })
    void seesEveryOldSpellingOfANumber(String number, String stored) {
        assertThat(PhoneNumbers.storedForms(number)).contains(stored.replaceAll("[^0-9+]", ""));
    }

    @ParameterizedTest
    @CsvSource({
            "+442079460105, 207 946 0105", "+6475557524, 647 555 7524", "+447700900123, 07700 900123",
            "+4552345678, 455 234 5678", "+4552345678, +1 455 234 5678", "+393331234567, +39 0333 1234567",
            "+390669820105, +39 6 6982 0105", "+442079460105, 7946 0105", "+442079460105, 2 079460105",
            "+914423456789, 442 345 6789", "+14423456789, 044 2345 6789",
    })
    void neverTakesTheSpellingOfAnotherNumberForThisOne(String number, String stored) {
        assertThat(PhoneNumbers.storedForms(number)).doesNotContain(stored.replaceAll("[^0-9+]", ""));
    }

    @ParameterizedTest
    @CsvSource({
            "020 7946 0105, +442079460105, true", "20 7946 0105, +442079460105, true", "07700 900123, +447700900123, true",
            "0412 345 678, +61412345678, true", "011 44 20 7946 0105, +442079460105, true", "06 6982 0105, +390669820105, true",
            "647 555 0123, +16475550123, true", "044 2345 6789, +914423456789, true", "098765 43210, +919876543210, true",
            "7946 0105, +442079460105, false", "555 0123, +15145550123, false", "4 555 0123, +15145550123, false",
            "020 7946 0106, +442079460105, false", "442 079 4601, +442079460105, false", "Mum, +15145550123, false",
            "'', +15145550123, false", "0, +15145550123, false",
    })
    void knowsWhenOnlyTheCountryCodeWasMissing(String saved, String number, boolean same) {
        assertThat(PhoneNumbers.isSameNumber(saved, number)).isEqualTo(same);
    }
}
