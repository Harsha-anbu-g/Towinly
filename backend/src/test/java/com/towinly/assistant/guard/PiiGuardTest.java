package com.towinly.assistant.guard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** What leaves for the model carries no phone numbers, emails or long digit runs. */
class PiiGuardTest {

    @Test
    void emailsAndPhoneNumbers_areReplaced() {
        assertThat(PiiGuard.redact("Call me on +1 (514) 555-0199 or write to mary.smith@example.com please"))
                .isEqualTo("Call me on [number] or write to [email] please");
        assertThat(PiiGuard.redact("my card is 4111 1111 1111 1111")).isEqualTo("my card is [number]");
    }

    @Test
    void shortNumbersPeopleAskAbout_survive() {
        assertThat(PiiGuard.redact("Are there 7 stages and 15 points? I am 72.")).isEqualTo("Are there 7 stages and 15 points? I am 72.");
    }

    @Test
    void numbersWrittenInOtherWays_areReplacedToo() {
        for (String number : new String[]{"514\u00a0555\u00a00199", "514\u2011555\u20110199", "514/555-0199",
                "\u0bef\u0bee\u0bed\u0bec\u0beb\u0bea\u0be9\u0be8\u0be7\u0be6"}) {
            assertThat(PiiGuard.redact("Call " + number + " today")).as(number).isEqualTo("Call [number] today");
        }
    }

    @Test
    void homeAddresses_areReplaced() {
        assertThat(PiiGuard.redact("I live at 12 Elm St H3G 1M8")).isEqualTo("I live at [address] [address]");
        assertThat(PiiGuard.redact("Come to 4500 rue Saint-Denis")).isEqualTo("Come to [address]");
    }

    @Test
    void ordinaryWordsWithNumbers_survive() {
        for (String plain : new String[]{"Come on 12/22/2026 please", "It is 5 minutes down the road",
                "2 people on my street help me", "I need a 10 minute drive", "At 3 pm for 2 hours"}) {
            assertThat(PiiGuard.redact(plain)).isEqualTo(plain);
        }
    }

    @Test
    void nullIsEmpty() {
        assertThat(PiiGuard.redact(null)).isEmpty();
    }

    @Test
    void aVeryLongRunOfDigitsNeverRunsOutOfStack() throws Exception {
        for (String unit : new String[]{"1", "1 ", "1,", "+1", "(1) - ", "a1", "1 a St ", "1111,", "111 Abc ", "abc - 6",
                "2000 ", "2000-", "12 No. 3 ", "Chennai 6", "5;"}) {
            String text = unit.repeat(20_000);
            Throwable[] died = new Throwable[1];
            Thread small = new Thread(null, () -> {
                PiiGuard.redact(text);
                PiiGuard.containsContact(text);
            }, "small-stack", 256 * 1024);
            small.setUncaughtExceptionHandler((t, e) -> died[0] = e);
            small.start();
            small.join();
            assertThat(died[0]).as(unit).isNull();
        }
    }

    @Test
    void theLongestMessageAllowedIsCheckedQuickly() {
        for (String unit : new String[]{"1", "+1", "a1", "a", "a@", "2000 ", "111 Abc ", "12 Abc Def ", "5;", " "}) {
            String text = unit.repeat(4000 / unit.length());
            org.junit.jupiter.api.Assertions.assertTimeout(java.time.Duration.ofSeconds(2), () -> PiiGuard.redact(text), unit);
        }
    }

    @Test
    void moreWaysToWriteAnAddress_areReplaced() {
        for (String address : new String[]{"12 Oak Drive", "12 oak drive", "9 Maple Dr", "77 King Court", "3 Park Way",
                "220 Sherbrooke West", "23, Anna Salai", "14 Gandhi Nagar", "12 Elm St"}) {
            assertThat(PiiGuard.redact("I live at " + address)).as(address).isEqualTo("I live at [address]");
        }
    }

    @Test
    void moreWaysToWriteANumber_areReplaced() {
        for (String number : new String[]{"514_555_0199", "514\u2022555\u20220199", "514,555,0199", "5,1,4,5,5,5,0,1,9,9"}) {
            assertThat(PiiGuard.redact("Call " + number)).as(number).isEqualTo("Call [number]");
        }
    }

    @Test
    void theTestersNumbersAndAddresses_areReplaced() {
        for (String number : new String[]{"98765,43210", "98765/43210", "044/2345/6789", "123,456,789",
                "4111,1111,1111,1111", "514:555:0199", "514|555|0199", "514~555~0199", "514;555;0199", "514\u2060555\u20600199"}) {
            assertThat(PiiGuard.redact("Call " + number + " now")).as(number).isEqualTo("Call [number] now");
            assertThat(PiiGuard.containsContact(number)).as(number).isTrue();
        }
        for (String address : new String[]{"14 The Esplanade", "12 Point Road", "8 Doors Lane", "11 Wellington Square",
                "7 Park Circle", "12 Elm Trail", "220 sherbrooke west", "9 Maple Dr"}) {
            assertThat(PiiGuard.redact("I live at " + address)).as(address).isEqualTo("I live at [address]");
        }
        assertThat(PiiGuard.redact("Chennai - 600 001")).isEqualTo("Chennai[address]");
        assertThat(PiiGuard.redact("pin code 600001")).isEqualTo("[address]");
    }

    @Test
    void theTestersOrdinarySentences_keepTheirWords() {
        for (String plain : new String[]{"I am 75, I drive", "It is 10 min drive", "age 78 cannot drive",
                "I saw 3 different Dr", "2 pills Dr. Chen gave", "Room 12 Montreal West Hospital",
                "bus 105 Sherbrooke West", "$250,000, 2019 was hard", "I am 80, he can not drive",
                "worked in 1990, 1995, 2000, 2005", "At 10:30, 11:45 or 12:15"}) {
            assertThat(PiiGuard.redact(plain)).isEqualTo(plain);
        }
    }

    @Test
    void ordinarySentences_keepTheirWords() {
        for (String plain : new String[]{"3 days until St Patrick's Day", "7 days before St Jean Baptiste",
                "2 blocks along Main Street", "2 rides St Mary's hospital", "I have 4 kids. St Francis is my parish",
                "I taught from 1950 \u2013 1985", "I taught from 1950-1985", "stages 1, 2, 3, 4, 5, 6, 7",
                "It cost 1,250,000 rupees", "a 5 km drive", "10 minute drive to the doctor", "2 visits Dr Chen"}) {
            assertThat(PiiGuard.redact(plain)).isEqualTo(plain);
            assertThat(PiiGuard.containsContact(plain)).as(plain).isFalse();
        }
    }

    @Test
    void roundFiveNumbersAndAddresses_areReplaced() {
        for (String number : new String[]{"5;1;4;5;5;5;0;1;9;9", "[514] 555-0199"}) {
            assertThat(PiiGuard.redact("Call " + number)).as(number).doesNotContain("0199").contains("[number]");
        }
        for (String address : new String[]{"12 No. 3 Road", "12 I Street", "Room 12 Elm Street", "Route 7 Main Street"}) {
            assertThat(PiiGuard.redact("I live at " + address)).as(address).contains("[address]")
                    .doesNotContain("Street").doesNotContain("Road");
        }
        for (String pin : new String[]{"my pin is 600001", "I live in Chennai 600028", "Chennai - 600 001"}) {
            assertThat(PiiGuard.redact(pin)).as(pin).contains("[address]").doesNotContain("600");
        }
    }

    @Test
    void roundFiveOrdinarySentences_keepTheirWords() {
        for (String plain : new String[]{"Walk 100 steps west of the church", "I taught 200 students east of here",
                "I lift 5 kg", "The visit is on 2026-12-22", "I worked in 1990 1995 2000", "It cost Rs 123,456,789",
                "I saved - 250000 rupees"}) {
            assertThat(PiiGuard.redact(plain)).isEqualTo(plain);
        }
    }

    @Test
    void roundSixNumbersAndAddresses_areReplaced() {
        for (String said : new String[]{"I live in mylapore - 600004", "I live in Chennai, 600028", "Chennai: 600028",
                "Tambaram 600045", "pin number 600001", "my code is 482913", "Chennai - 600 001"}) {
            assertThat(PiiGuard.redact(said)).as(said).contains("[address]").doesNotContainPattern("\\d");
        }
        for (String said : new String[]{"Aadhaar 2012 1999 2005", "my card is 2011 1999 2005 1987", "123/456/789",
                "Aadhaar number: 2012 1999 2005"}) {
            assertThat(PiiGuard.redact(said)).as(said).contains("[number]").doesNotContainPattern("\\d");
            assertThat(PiiGuard.containsContact(said)).as(said).isTrue();
        }
        for (String home : new String[]{"1455 sherbrooke west", "12 elm dr", "room 12 elm street", "1965 King Street"}) {
            assertThat(PiiGuard.redact("I live at " + home)).as(home).contains("[address]")
                    .doesNotContainIgnoringCase("street").doesNotContainIgnoringCase("elm").doesNotContain("sherbrooke");
        }
        assertThat(PiiGuard.redact("1455 sherbrooke west every day")).isEqualTo("[address] every day");
        assertThat(PiiGuard.redact("I live in 1965 King Street")).isEqualTo("I live in [address]");
    }

    @Test
    void roundSixOrdinarySentences_keepTheirWords() {
        for (String plain : new String[]{"See you 2026-12-22 10:30", "It is on 22-12-2026", "Budget - 300000",
                "In 1965 King Street was quiet", "ages 65 70 75 80", "my pin is 250000", "Delhi 200000 people came",
                "Take bus 80 Du Parc Avenue", "It cost Rs 150500", "I walked 123456 steps", "I paid 150500 rupees",
                "Walk 500 metres west every day", "2 pills Dr. Chen gave", "I saw 3 different Dr", "Rs 514,555,019"}) {
            assertThat(PiiGuard.redact(plain)).isEqualTo(plain);
            assertThat(PiiGuard.containsContact(plain)).as(plain).isFalse();
        }
    }

    /** Every sentence the testers brought back: what must not leave, and after the arrow what must be gone. */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "call me on 22 12 34 56 | 22 12 34 56",
            "my landline is 28 36 12 45 | 28 36 12 45",
            "Phone: 24 83 12 34 | 24 83 12 34",
            "my card ends in 65 70 75 80 | 65 70 75 80",
            "Chennai 600028 Rs 500 a month | 600028",
            "pin 600028 people here are kind | 600028",
            "my code is 048213 | 048213",
            "912345 | 912345",
            "912345 is what it says | 912345",
            "My SIN is 123/456/789, keep it safe | 123/456/789",
            "Adyar,600020 | 600020",
            "my zip:600045 | 600045",
            "Mylapore 600 004 | 600 004",
            "Aadhaar - 2012 1999 2005 | 2012 1999 2005",
            "my visa 2011 1999 2005 1987 | 2011 1999 2005 1987",
            "$514,555,0199 | 514,555,0199",
            "In 1965 King Street, Toronto you will find me | 1965 King Street",
            "By 1965 King Street, Toronto you will find me | 1965 King Street",
            "Take the bus 12 Elm Street is my stop | 12 Elm Street",
            "12 elm dr toronto | 12 elm dr",
            "12 elm dr apt 4 | 12 elm dr",
            "my order code is 482913 | 482913",
            "I live in mylapore - 600004 | 600004",
            "+49 22 12 2026 | 22 12 2026",
    })
    void whatMayBePrivate_neverLeaves(String said, String mustBeGone) {
        assertThat(PiiGuard.redact(said)).doesNotContain(mustBeGone).containsPattern("\\[(number|address)]");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "I paid 150500 for the scooter",
            "my pension is 125500 a year",
            "There were 452300 fans",
            "Order 123456 has arrived",
            "Reference - 450123",
            "We walked 100 paces west every day",
            "There were no 2019 2020 2021 meetings",
            "By 1965 King Street was quiet",
            "In 1965 King Street was quiet",
            "Since 1965 King Street has been quiet",
            "22.12.2026",
            "22 12 2026",
            "The visit is on 22.12.2026 10:30",
            "from 2026-12-22 - 2026-12-28",
            "School years 2019-20 2020-21 2021-22",
            "I lived there 1850, 1900, 1950, 2000",
            "ages 65 70 75 80",
            "2 pills dr chen gave",
            "On 12 december dr chen comes",
            "On 12 December Dr Chen comes",
            "Take bus 80 Du Parc Avenue",
            "It cost 1,250,000 rupees",
    })
    void ordinaryText_keepsItsWords_andNeverHidesAnAnswer(String said) {
        assertThat(PiiGuard.redact(said)).isEqualTo(said);
        assertThat(PiiGuard.containsContact(said)).isFalse();
    }

    @Test
    void datesAndYearsInAList_neverHideAWholeAnswer() {
        for (String answer : new String[]{
                "Your friendship steps:\n1. 2019\n2. 2020\n3. 2021",
                "- 2026-12-22\n- 2026-12-28",
                "1. 2026-12-22 Lift\n2. 2026-12-28 Shopping",
                "Call Rita on 2026-12-22.",
                "Request number 3 - 2026-12-22",
                "You worked in 1990 1995 2000 and 2019 - 2021."}) {
            assertThat(PiiGuard.containsContact(answer)).as(answer).isFalse();
        }
        assertThat(PiiGuard.containsContact("1. Call Rita\n2. 514-555-0199")).isTrue();
        assertThat(PiiGuard.containsContact("Call her on 22 12 34 56")).isTrue();
        assertThat(PiiGuard.containsContact("Your request was number 22 12 2026")).isFalse();
    }

    @Test
    void aPhoneOrCardSplitOverLines_orWrittenLikeADate_isStillCaught() {
        for (String answer : new String[]{
                "Her phone number is 514\n555\n0199", "Phone:\n514-555\n0199", "Card number: 4111 1111\n1111 1111",
                "Her phone is 22 12 2026", "Card number 22 12 2026"}) {
            assertThat(PiiGuard.containsContact(answer)).as(answer).isTrue();
        }
    }

    @Test
    void anyFourThousandCharacters_takeUnderFiftyMilliseconds() {
        String[] units = {"1", "+1", "a1", "a", "a@", "a.", "2000 ", "2000-", "111 Abc ", "12 Abc Def ", "5;", " ", "12 elm dr ", "600 004 ",
                "In 1965 King Street ", "the bus 12 Elm ", "22.12.2026 ", "my pin is ", "pin 600001 ", "Chennai - ", "aadhaar no no ", "12 rue Abc ",
                "22 12 34 56 ", "1500 word west ", "there were ", "123,456,", "- ", "1.", "\u0be7 "};
        for (String unit : units) {
            String text = unit.repeat(4000 / unit.length());
            long best = Long.MAX_VALUE;
            for (int i = 0; i < 25 && best >= 50_000_000; i++) {
                long started = System.nanoTime();
                PiiGuard.redact(text);
                PiiGuard.containsContact(text);
                best = Math.min(best, System.nanoTime() - started);
            }
            assertThat(best / 1_000_000).as("milliseconds for " + unit).isLessThan(50);
        }
    }
}
