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
     * when it could belong to two countries: a guess here would reach a stranger.
     */
    public static Optional<String> toSave(String typed, User member) {
        if (numberAndPlaceDisagree(member)) return typedWithCountry(typed) ? normalise(typed, member) : Optional.empty();
        if (countryKnown(member)) return normalise(typed, member);
        Set<String> numbers = possible(typed);
        return numbers.size() == 1 ? Optional.of(numbers.iterator().next()) : Optional.empty();
    }

    /** The ways this number may have been stored, digits only, back when it was kept as typed. */
    public static Set<String> storedForms(String number) {
        String digits = number.replaceAll("\\D", "");
        Set<String> forms = new LinkedHashSet<>(Set.of(digits));
        if (number.startsWith("+1")) forms.add(digits.substring(1));
        if (number.startsWith("+91")) forms.addAll(Set.of(digits.substring(2), "0" + digits.substring(2)));
        return forms;
    }

    private static boolean typedWithCountry(String typed) {
        if (typed == null) return false;
        String digits = typed.replaceAll("\\D", "");
        return typed.trim().startsWith("+") || digits.startsWith("00") || digits.length() >= 11 && !digits.startsWith("0");
    }

    private static boolean countryKnown(User member) {
        return member != null && (ownNumber(member) != null || hasPlace(member));
    }

    /** Someone with an Indian number who lives elsewhere, or the other way round, could mean either country. */
    private static boolean numberAndPlaceDisagree(User member) {
        if (member == null || !hasPlace(member)) return false;
        String own = ownNumber(member);
        return own != null && own.startsWith("+91") != placeIsInIndia(member);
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
        boolean italy = digits.startsWith("39") || digits.startsWith("0039");
        return italy ? digits : BRACKETED_ZERO.matcher(typed).replaceFirst("").replaceAll("\\D", "");
    }

    /** The member's own number in its "+" form, or null while it could be from two countries. */
    private static String ownNumber(User member) {
        String own = member.getPhone();
        if (own == null || own.startsWith("+")) return own;
        Set<String> numbers = possible(own);
        return numbers.size() == 1 ? numbers.iterator().next() : null;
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
        return lat > 6 && lat < 37 && lng > 68 && lng < 98;
    }
}
