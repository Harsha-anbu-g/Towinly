package com.towinly.common.service;

import com.towinly.common.entity.User;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns a phone number the way people type it into the "+" form a text can be sent to. */
public final class PhoneNumbers {

    private static final Pattern TYPED = Pattern.compile("[+0-9 \\u00a0().\\-/]+");
    private static final Pattern NORTH_AMERICA = Pattern.compile("[2-9]\\d{2}[2-9]\\d{6}");
    private static final Pattern INDIA = Pattern.compile("[6-9]\\d{9}");
    private static final Pattern WITH_COUNTRY_CODE = Pattern.compile("[1-9]\\d{7,14}");

    /** Countries whose numbers drop their first 0 once the country code is there. */
    private static final Pattern EXTRA_ZERO = Pattern.compile("(33|44|49|61|64|91|92|94)0(?=\\d{6})");
    private static final Pattern BRACKETED_ZERO = Pattern.compile("\\(\\s*0\\s*\\)");
    private static final Pattern COUNTRY_CODE = Pattern.compile(
            "[17]|2[07]|3[0-469]|4[013-9]|5[1-8]|6[0-6]|8[1246]|9[0-58]|\\d{3}");
    /** Canada and the US dial no 0 at home. Italy always keeps its own. */
    private static final Set<String> NO_ZERO_TO_DROP = Set.of("1", "39");

    /**
     * From west to east, {longitude, latitude}: everything north of this line is surely Canada or the US.
     * It stays 40 km north of Mexico, then runs between Florida and Cuba and west of the Bahamas.
     */
    private static final double[][] SOUTHERN_EDGE = {
            {-169, 32.9}, {-117.3, 32.9}, {-114.8, 33.08}, {-114.45, 33.05}, {-114.1, 32.67}, {-111, 31.7},
            {-108.8, 31.7}, {-108.4, 32.15}, {-106.35, 32.15}, {-106, 31.84}, {-104.8, 31.04}, {-104.5, 30.7},
            {-104.35, 30.3}, {-104, 29.82}, {-103.3, 29.55}, {-102.95, 30.02}, {-102.4, 30.26}, {-101.25, 30.15},
            {-100.35, 29.42}, {-100, 28.67}, {-99.1, 27.7}, {-98.95, 27}, {-98.8, 26.73}, {-97.6, 26.33},
            {-97.1, 26.36}, {-97, 26}, {-83.3, 26}, {-83.2, 24.4}, {-79.95, 24.4}, {-79.9, 32.5}, {-52, 32.5}};

    /**
     * {longitude, latitude} around the parts of India that are surely India, 10 to 40 km inside its land
     * borders. The sea is included, so the islands are too, and Sri Lanka is left out.
     */
    private static final double[][] INDIA_EDGE = {
            {68.2, 23.5}, {68, 21}, {71, 7.5}, {78.2, 7.5}, {79.2, 9.1}, {79.6, 10.2}, {80.6, 11.5}, {82, 11}, {92, 6.5},
            {94.2, 6.5}, {94.2, 14}, {88.7, 21.3}, {88.65, 22.6}, {88.55, 23.2}, {88.4, 23.6}, {88.3, 24.1}, {87.95, 24.5},
            {88.1, 24.85}, {88.3, 25.1}, {88.15, 25.4}, {88.2, 25.9}, {88.2, 26.3}, {88.35, 26.55}, {88.6, 26.6},
            {89.1, 26.5}, {89.8, 26.25}, {89.95, 25.95}, {90.1, 25.35}, {91.9, 25.3}, {92.5, 25.1}, {92.5, 24.5},
            {92.45, 24.2}, {92.55, 23.5}, {92.7, 22.6}, {93, 22.6}, {93, 23.5}, {93.3, 24}, {94, 24.2}, {94.3, 24.8},
            {94.5, 25.5}, {95, 26.4}, {96, 27.2}, {96.9, 27.6}, {96.7, 28.1}, {95.5, 28.6}, {94, 28.3}, {92.2, 27.4},
            {92.2, 26.85}, {91.9, 26.7}, {89.2, 26.65}, {88.95, 26.9}, {88.75, 27.2}, {88.7, 27.8}, {88.25, 27.8},
            {88.2, 26.7}, {88, 26.3}, {87.2, 26.25}, {86, 26.45}, {85.2, 26.6}, {84.7, 26.8}, {84, 27.2}, {83.4, 27.3},
            {82.7, 27.35}, {81.6, 27.85}, {80.6, 28.4}, {80, 28.75}, {80, 29.2}, {80.2, 29.8}, {80.4, 30.2},
            {79.4, 30.8}, {78.7, 31.2}, {78.5, 32.3}, {78.9, 33}, {78.2, 34.2}, {77, 34.6}, {76.2, 34.4}, {74.8, 34.35},
            {74.3, 34.1}, {74.4, 33.3}, {74.74, 32.75}, {75, 32.6}, {75.35, 32.3}, {75.15, 32}, {74.75, 31.75}, {74.8, 31.2},
            {74.65, 30.9}, {74.15, 30.35}, {73.85, 29.95}, {73.5, 29.4}, {73.1, 28.95}, {72.4, 28.4}, {71.8, 27.8},
            {70.6, 27.6}, {70, 27.1}, {70.4, 26.5}, {70.4, 25.9}, {71, 25.6}, {71.3, 24.8}, {70.9, 24.2}, {68.9, 23.9}};

    private PhoneNumbers() {}

    /**
     * @param member whose country is assumed when the number was typed without a code
     * @return the number as + and digits, or empty when it cannot be a phone number
     */
    public static Optional<String> normalise(String typed, User member) {
        if (typed == null || !TYPED.matcher(typed).matches()) return Optional.empty();
        String digits = typed.replaceAll("\\D", "");
        if (typed.trim().startsWith("+")) return international(withoutBracketedZero(typed));
        if (digits.startsWith("00")) return international(withoutBracketedZero(typed).substring(2));
        if (dialledFromAmerica(digits)) return international(withoutBracketedZero(typed).substring(3));

        String local = digits.startsWith("0") ? digits.substring(1) : digits;
        boolean tenDigits = digits.length() == 10 || digits.length() == 11 && digits.startsWith("0");
        if (tenDigits && livesInIndia(member)) {
            return INDIA.matcher(local).matches() ? Optional.of("+91" + local) : Optional.empty();
        }
        if (NORTH_AMERICA.matcher(digits).matches()) return Optional.of("+1" + digits);
        if (digits.length() == 11 && digits.startsWith("1")) return international(digits);
        if (digits.length() == 12 && digits.startsWith("91")) return international(digits);
        return Optional.empty();
    }

    /** Every number this could be, when nothing says which country it is from. */
    public static Set<String> possible(String typed) {
        Set<String> numbers = new LinkedHashSet<>();
        normalise(typed, null).ifPresent(numbers::add);
        if (typed != null && TYPED.matcher(typed).matches() && !typed.trim().startsWith("+")) {
            String digits = typed.replaceAll("\\D", "");
            String local = digits.startsWith("0") ? digits.substring(1) : digits;
            if (INDIA.matcher(local).matches()) numbers.add("+91" + local);
        }
        return numbers;
    }

    /**
     * The "+" form of a number a member typed. Empty when it cannot be a phone number, or
     * when nothing says which country it is from: a guess here would reach a stranger.
     */
    public static Optional<String> toSave(String typed, User member) {
        if (typedWithCountry(typed)) return normalise(typed, member);
        return switch (countryOf(member)) {
            case INDIA, NORTH_AMERICA -> normalise(typed, member);
            case SOMEWHERE_ELSE, UNKNOWN -> Optional.empty();
        };
    }

    /**
     * Where a text to a saved number goes, or empty when its country is unclear. One saved with a
     * "+" is always tried, and so is an old one without it that fits a single country: an SOS that
     * stays silent is worse than a text to a landline.
     */
    public static Optional<String> toText(String saved, User member) {
        return toSave(saved, member)
                .or(() -> Optional.ofNullable(saved).filter(s -> s.startsWith("+")))
                .or(() -> countryOf(member) == Country.UNKNOWN ? onlyPossible(saved) : Optional.empty());
    }

    /** False for a saved number without its "+" when nothing says which country it is from. */
    public static boolean countryIsKnown(String saved, User member) {
        return saved != null && saved.startsWith("+") || toSave(saved, member).isPresent();
    }

    private static Optional<String> onlyPossible(String typed) {
        Set<String> numbers = possible(typed);
        return numbers.size() == 1 ? Optional.of(numbers.iterator().next()) : Optional.empty();
    }

    /**
     * The ways this number may be stored: with + or 00 or 011 or nothing in front of its country
     * code, or without the code, and with or without the 0 people dial at home. A spelling that is
     * read as another number is left out.
     */
    public static Set<String> storedForms(String number) {
        String digits = number.replaceAll("\\D", "");
        String code = countryCode(digits);
        String local = digits.substring(code.length());
        Set<String> atHome = new LinkedHashSet<>(Set.of(local));
        if (!NO_ZERO_TO_DROP.contains(code)) atHome.add("0" + local);

        Set<String> forms = new LinkedHashSet<>(atHome);
        atHome.forEach(typed -> forms.add(code + typed));
        forms.removeIf(typed -> !possible(typed).isEmpty() && !possible(typed).contains("+" + digits));
        for (String typed : atHome) forms.addAll(Set.of("+" + code + typed, "00" + code + typed, "011" + code + typed));
        return forms;
    }

    /** Whether a number saved without its country is this full one: only the country code or a first 0 is missing. */
    public static boolean isSameNumber(String savedWithoutCountry, String number) {
        String saved = savedWithoutCountry.replaceAll("[^0-9+]", "");
        String digits = number.replaceAll("\\D", "");
        String local = digits.substring(countryCode(digits).length());
        return storedForms(number).contains(saved) || withoutFirstZeros(saved).equals(withoutFirstZeros(local));
    }

    private static String countryCode(String digits) {
        Matcher code = COUNTRY_CODE.matcher(digits);
        return code.lookingAt() ? code.group() : "";
    }

    private static String withoutFirstZeros(String digits) {
        return digits.replaceFirst("^0+", "");
    }

    private static boolean typedWithCountry(String typed) {
        if (typed == null) return false;
        String digits = typed.replaceAll("\\D", "");
        return typed.trim().startsWith("+") || digits.startsWith("00") || dialledFromAmerica(digits)
                || digits.length() >= 11 && !digits.startsWith("0");
    }

    /** "011 44 20 7946 0105". A Delhi landline starts with 011 too, and is one digit shorter than the shortest of these. */
    private static boolean dialledFromAmerica(String digits) {
        return digits.startsWith("011") && digits.length() >= 12;
    }

    private enum Country { INDIA, NORTH_AMERICA, SOMEWHERE_ELSE, UNKNOWN }

    /** Someone with an Indian number who lives elsewhere, or the other way round, could mean either country. */
    private static Country countryOf(User member) {
        if (member == null) return Country.UNKNOWN;
        Country byNumber = countryOfNumber(ownNumber(member));
        Country byPlace = hasPlace(member) ? countryOfPlace(member) : Country.UNKNOWN;
        if (byNumber == Country.UNKNOWN) return byPlace;
        if (byPlace == Country.UNKNOWN || byPlace == byNumber) return byNumber;
        boolean surelyPlusOne = byNumber == Country.NORTH_AMERICA && member.getPhone().startsWith("+");
        return surelyPlusOne && byPlace != Country.INDIA ? byNumber : Country.SOMEWHERE_ELSE;
    }

    private static Country countryOfNumber(String number) {
        if (number == null) return Country.UNKNOWN;
        if (number.startsWith("+91")) return Country.INDIA;
        return number.startsWith("+1") ? Country.NORTH_AMERICA : Country.SOMEWHERE_ELSE;
    }

    private static Country countryOfPlace(User member) {
        if (placeIsInIndia(member)) return Country.INDIA;
        double lat = member.getLocationLat().doubleValue();
        double lng = member.getLocationLng().doubleValue();
        return isClearlyNorthAmerican(lat, lng) ? Country.NORTH_AMERICA : Country.SOMEWHERE_ELSE;
    }

    private static boolean isClearlyNorthAmerican(double lat, double lng) {
        boolean hawaii = lat > 18.5 && lat < 22.5 && lng > -161 && lng < -154;
        if (hawaii) return true;
        double westOfGreenland = lat > 75 ? -75 : lat > 60 ? -61 : -52;
        return lng > -169 && lng < westOfGreenland && lat < 84 && lat > southernEdge(lng);
    }

    private static double southernEdge(double lng) {
        int east = 1;
        while (SOUTHERN_EDGE[east][0] < lng) east++;
        double[] from = SOUTHERN_EDGE[east - 1];
        double[] to = SOUTHERN_EDGE[east];
        return from[1] + (to[1] - from[1]) * (lng - from[0]) / (to[0] - from[0]);
    }

    private static boolean hasPlace(User member) {
        return member.getLocationLat() != null && member.getLocationLng() != null;
    }

    private static Optional<String> international(String digits) {
        if (digits.startsWith("1")) {
            String rest = digits.length() == 12 && digits.startsWith("11") ? digits.substring(2) : digits.substring(1);
            return NORTH_AMERICA.matcher(rest).matches() ? Optional.of("+1" + rest) : Optional.empty();
        }
        Matcher extraZero = EXTRA_ZERO.matcher(digits);
        String clean = extraZero.lookingAt() ? extraZero.group(1) + digits.substring(extraZero.end()) : digits;
        return WITH_COUNTRY_CODE.matcher(clean).matches() ? Optional.of("+" + clean) : Optional.empty();
    }

    /** "+44 (0)20 7946 0105" means +44 20. Italy is the one that keeps the 0. */
    private static String withoutBracketedZero(String typed) {
        String digits = typed.replaceAll("\\D", "");
        boolean italy = digits.startsWith("39") || digits.startsWith("0039") || digits.startsWith("01139");
        return italy ? digits : BRACKETED_ZERO.matcher(typed).replaceFirst("").replaceAll("\\D", "");
    }

    /** The member's own number in its "+" form, or null while it could be from two countries. */
    private static String ownNumber(User member) {
        String own = member.getPhone();
        if (own == null || own.startsWith("+")) return own;
        return onlyPossible(own).orElse(null);
    }

    private static boolean livesInIndia(User member) {
        if (member == null) return false;
        String own = ownNumber(member);
        if (own != null) return own.startsWith("+91");
        return hasPlace(member) && placeIsInIndia(member);
    }

    private static boolean placeIsInIndia(User member) {
        double lat = member.getLocationLat().doubleValue();
        double lng = member.getLocationLng().doubleValue();
        boolean inside = false;
        for (int i = 0, j = INDIA_EDGE.length - 1; i < INDIA_EDGE.length; j = i++) {
            double[] a = INDIA_EDGE[i];
            double[] b = INDIA_EDGE[j];
            boolean crosses = a[1] > lat != b[1] > lat && lng < (b[0] - a[0]) * (lat - a[1]) / (b[1] - a[1]) + a[0];
            if (crosses) inside = !inside;
        }
        return inside;
    }
}
