package com.towinly.assistant.guard;

import org.junit.jupiter.api.Test;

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
        for (String unit : new String[]{"1", "1 ", "1,", "+1", "(1) - ", "a1", "1 a St ", "1111,", "111 Abc ", "abc - 6"}) {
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
}
