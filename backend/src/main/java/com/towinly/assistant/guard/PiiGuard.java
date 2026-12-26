package com.towinly.assistant.guard;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps phone numbers, email addresses, street addresses and long digit runs
 * (cards, accounts) out of what leaves for the model. The helper never needs
 * them, and a person who types their own number into a chat box should not have
 * it sent to a third party. Short numbers people ask about (7 stages, 15 points,
 * age 72) are left alone.
 */
public final class PiiGuard {

    private static final String GAP = "[\\s\\p{Z}\\p{Pd}\\p{Cf}\\u2212()\\[\\]._*|~\\u2022\\u00B7]*+";
    private static final String APART = "\\s?[/,:;]\\s?";
    private static final String MONEY = "\\p{Sc}";

    static final Pattern EMAIL = Pattern.compile("(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]++@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    /** Numbers a person could be reached or charged on, in any script and however they are spaced out. */
    private static final List<Pattern> NUMBERS = List.of(
            // 514/555-0199. A date such as 12/22/2026 has no three digits before a slash, so it stays.
            Pattern.compile("(?<![\\p{Nd}" + MONEY + "])\\p{Nd}{3}" + APART + "\\p{Nd}{3}[\\s\\p{Z}\\p{Pd}./,:;]*\\p{Nd}{4}(?!\\p{Nd})"),
            // $514,555,0199: no price ends in a group of four.
            Pattern.compile("(?<!\\p{Nd})\\p{Nd}{3}([,/])\\p{Nd}{3}\\1\\p{Nd}{4}(?!\\p{Nd})"),
            // 98765/43210 and 044/2345/6789, the way numbers are written in India.
            Pattern.compile("(?<!\\p{Nd})\\p{Nd}{5}" + APART + "\\p{Nd}{5}(?!\\p{Nd})"),
            Pattern.compile("(?<!\\p{Nd})0\\p{Nd}{1,4}" + APART + "\\p{Nd}{3,4}" + APART + "\\p{Nd}{4}(?!\\p{Nd})"),
            // A card, 4111,1111,1111,1111, and a nine-digit number, 123,456,789, but not a list of years or a price.
            Pattern.compile("(?<!\\p{Nd})(?!(?:19|20)\\d{2})\\p{Nd}{4}(?:" + APART + "\\p{Nd}{4}){3}(?!\\p{Nd})"),
            Pattern.compile("(?<![\\p{Nd}," + MONEY + "])(?<!" + MONEY + "\\s)(?<!(?i:rs|inr|cad|usd)\\.?\\s)\\p{Nd}{3}([,/])\\p{Nd}{3}\\1\\p{Nd}{3}(?!\\p{Nd}|[,/]\\p{Nd})"),
            // 5,1,4,5,5,5,0,1,9,9. Ten or more, so counting from 1 to 7 stays.
            Pattern.compile("\\p{Nd}(?:\\s?[,;]\\s?\\p{Nd}){9,}+"),
            // Seven or more digits. The possessive loop matters: without it a long run overflows the stack.
            Pattern.compile("\\+?\\p{Nd}(?:" + GAP + "\\+?\\p{Nd}){6,}+"));
    private static final String YEAR = "(?:1[89]|20)\\d{2}";
    /** 2026-12-22, 22.12.2026 or 22 12 2026. */
    private static final Pattern DATE = Pattern.compile("(?<!\\d)(?:(?:19|20)\\d{2}([\\p{Pd}.\\s])(?:0?[1-9]|1[0-2])\\1(?:0?[1-9]|[12]\\d|3[01])"
            + "|(?:0?[1-9]|[12]\\d|3[01])([\\p{Pd}.\\s])(?:0?[1-9]|[12]\\d|3[01])\\2(?:19|20)\\d{2})(?!\\d)");
    /** 1950 - 1985, 2019 2020 2021 or 2019-20 2020-21, with or without the number of a list in front. */
    private static final Pattern YEARS = Pattern.compile("\\D*(?:\\d{1,2}[.)]\\s+)?(?:" + YEAR + "(?:\\p{Pd}\\d{2}(?!\\d))?(?:\\D++|$)){1,40}+");
    /** 65 70 75 80 can be four ages, or a phone number written in pairs. */
    private static final Pattern PAIRS = Pattern.compile("\\d{2}(?:\\s\\d{2}){3}");

    // The words around a number say what it is. Each of these is read up to the number itself.
    private static final String IS = "(?:\\s+(?:is|was|are|were|no|number)\\b\\.?)*[\\s:,\\p{Pd}]*$";
    /** Said before digits that are a card or an ID, even when they look like years. */
    private static final Pattern CARD_WORD = Pattern.compile("(?i)\\b(?:aadhaar|aadhar|card|visa|mastercard|account|a/c|sin|passport|number|no\\.)" + IS);
    /** The ones that name a card or an ID. "Request number 2026-12-22" names a day. */
    private static final Pattern CARD_NAME = Pattern.compile("(?i)\\b(?:aadhaar|aadhar|card|visa|mastercard|account|a/c|sin|passport)" + IS);
    private static final Pattern PHONE_WORD = Pattern.compile("(?i)\\b(?:phone|telephone|tel|mobile|cell|landline|call|text|reach|whatsapp|fax|(?:me|him|her|us|them)\\s+(?:on|at)|ends\\s+in)"
            + "(?:\\s+(?:me|him|her|us|them|on|at))*" + IS);
    /** The ones that name a number. "Call me on 22.12.2026" names a day. */
    private static final Pattern PHONE_NAME = Pattern.compile("(?i)\\b(?:phone|telephone|tel|mobile|cell|landline|whatsapp|fax)" + IS);
    private static final Pattern AGE_WORD = Pattern.compile("(?i)\\b(?:ages?|aged|sizes?|prices?|scores?)" + IS);
    /** Six digits after these are a PIN code or a one-time code. */
    private static final Pattern CODE_WORD = Pattern.compile("(?i)\\b(?:pin|code|zip|postcode|otp|chennai|madurai|coimbatore|salem|trichy|mumbai"
            + "|delhi|pune|kolkata|hyderabad|bangalore|bengaluru|nadu)" + IS);
    /** Six digits after these are money, a count or an order. */
    private static final Pattern AMOUNT_BEFORE = Pattern.compile("(?i)(?:\\p{Sc}|\\b(?:rs|inr|cad|usd)\\.?|\\b(?:pa(?:y|ys|id)|costs?|spen[dt]|saved?|earn(?:s|ed)?|won|lost"
            + "|owe[sd]?|sold|bought|worth|prices?|pension|salary|income|rent|budget|total|population|walked|counted|there(?:'s|’s|\\s+(?:is|are|was|were))"
            + "|orders?|reference|ref|tickets?|invoice|receipt|bill)\\b\\.?)(?:\\s+(?:me|us|of|about|around|nearly|almost|over|only))*" + IS);
    private static final Pattern AMOUNT_AFTER = Pattern.compile("(?i)^\\s*(?:(?:rs|inr|cad|usd)\\b(?!\\.?\\s*\\d)|(?:rupees?|dollars?|people|persons?|steps|km|kilomet(?:er|re)s?|years?|times"
            + "|(?:a|an|per|each|every)\\s+(?:day|week|month|year))\\b)");
    /** A name straight before the digits: "Adyar,600020" or "mylapore - 600004". */
    private static final Pattern PLACE_BEFORE = Pattern.compile("(?:\\p{Lu}\\p{L}{3,}[\\s,:]{0,3}|\\p{L}{3}\\s?\\p{Pd}\\s?)$");

    private static final Pattern POSTCODE = Pattern.compile("(?i)\\b[a-z]\\d[a-z][\\s\\p{Z}\\p{Pd}]?\\d[a-z]\\d\\b");
    /** Six digits, "600001" or "600 001", with the words "pin code" or the dash that introduce them. */
    private static final Pattern SIX_DIGITS = Pattern.compile("(?i)(?:\\bpin(?:\\s?(?:code|number|no))?(?:\\s+is)?\\s*[:\\p{Pd}]?\\s*|(?<=\\p{L}{3})\\s?\\p{Pd}\\s?)?"
            + "((?<![\\d" + MONEY + "])(?<!\\d[.,/:])\\d{3}(\\s?)\\d{3})(?!\\d|[.,/:]\\d)");
    private static final String NOT_A_STREET_NAME = "(?!(?:on|in|the|my|down|up|across|along|near|past|by|of|a|at|from|this"
            + "|i|we|you|he|she|they|it|do|does|did|not|no|never|still|cannot|can't|can’t|don't|don’t|min|mins|different|same|other"
            + "|our|your|and|or|to|with|for|until|till|before|after|since|is|are|was|can|could|will|who|more"
            + "|years?|months?|weeks?|days?|hours?|minutes?|points?|times|km|kilomet(?:er|re)s?|miles?|blocks?|stops?|doors?"
            + "|paces?|o'clock|people|persons?|friends?|helpers?|kids?|children|visits?|rides?|trips?|meals?|cats?|dogs?|kg|lbs?|sets?|steps?|students?|met(?:er|re)s?|feet|yards?|houses?)\\b)";
    /** "On 12 December Dr Chen comes". */
    private static final String NOT_A_DATE = "(?!(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+dr\\b)";
    /** "Since 1965 King Street has been quiet" is a memory. */
    private static final Pattern YEAR_BEFORE = Pattern.compile("(?i)\\b(?:since|until|before|after|around)\\s$");
    /** "In 1965 King Street was quiet" is one too. "In 1965 King Street, Toronto" and "I live in 1965 King Street" are homes. */
    private static final Pattern MAYBE_YEAR_BEFORE = Pattern.compile("(?i)(?:(?:^|[.!?]\\s)in|\\bby)\\s$");
    private static final Pattern MEMORY_AFTER = Pattern.compile("(?i)^\\s+(?:was|were|had|looked|felt|became|changed|used)\\b");
    /** "Bus 105" is a line. "Take the bus 12 Elm Street" has an address after it. */
    private static final String NOT_A_BUS = "(?<!(?<!\\bthe\\s)\\bbus\\s)";
    /** "12 Elm St", "4500 rue Saint-Denis", "23, Anna Salai". Words such as "on my street" are not an address. */
    private static final Pattern STREET = Pattern.compile("(?iu)(?<!\\b(?:room|line|route|ward|gate|floor|platform)\\s)" + NOT_A_BUS + "\\b\\d{1,6}[a-z]?,?\\s+" + NOT_A_DATE + "(?:"
            + "(?:" + NOT_A_STREET_NAME + "[\\p{L}\\d'’.-]+\\s+){1,3}"
            + "(?:street|st|avenue|ave|road|rd|boulevard|blvd|lane|crescent|cres|drive|court|terrace|salai|nagar"
            + "|(?-i:Ct|Way|Place))\\b\\.?"
            // Written as a name, "8 Doors Lane" or "7 Park Circle", nothing in it is an everyday word.
            + "|(?-i:(?:\\p{Lu}[\\p{L}'’.-]+\\s+){1,3}(?:Street|St|Avenue|Ave|Road|Rd|Lane|Drive|Dr|Court|Square|Circle|Trail)\\b\\.?)"
            // "12 elm dr toronto", but not "2 pills dr chen gave".
            + "|" + NOT_A_STREET_NAME + "[\\p{L}'’-]{3,}\\s+dr\\b\\.?(?<!\\b(?:pills?|tablets?|capsules?|drops|doses?|tests?|letters?|calls?|appointments?|different|good|new)\\sdr\\.?)"
            + "|(?-i:(?:No\\.?\\s*\\d{1,3}|[A-Z])\\s+(?:Street|St|Avenue|Ave|Road|Rd))\\b\\.?"
            + "|the\\s+esplanade\\b"
            + "|(?:rue|avenue|boulevard|chemin)\\s+[\\p{L}\\d'’.-]+(?:\\s+\\p{Lu}[\\p{L}'’.-]+)?"
            + "|(?<=\\b\\d{3,5}\\s)" + NOT_A_STREET_NAME + "\\p{L}{4,}\\s+(?:west|east)\\b(?!\\s+of\\b)"
            + "|" + NOT_A_STREET_NAME + "(?-i:\\p{Lu}[\\p{L}'’-]+\\s+(?:West|East|North|South|Ouest|Est|W|E))\\b)"
            + "|(?<=\\b(?:room|ward|floor)\\s)\\d{1,6}[a-z]?,?\\s+(?:" + NOT_A_STREET_NAME + "[\\p{L}'’.-]+\\s+){1,3}(?:street|st|avenue|ave|road|rd|lane|drive|court)\\b\\.?"
            // "Room 12 Elm Street" and "Route 7 Main Street", but not "bus 12 on my street".
            + "|" + NOT_A_BUS + "(?-i:\\b\\d{1,6}[a-z]?,?\\s+(?:\\p{Lu}[\\p{L}'’.-]+\\s+){1,3}(?:Street|St|Avenue|Ave|Road|Rd|Lane|Drive|Court|Salai|Nagar)\\b\\.?)");

    private PiiGuard() {}

    /** What leaves for the model. Anything that may be private is hidden. */
    public static String redact(String text) {
        if (text == null) return "";
        String out = EMAIL.matcher(text).replaceAll("[email]");
        for (Pattern number : NUMBERS) {
            out = hide(number, out, "[number]", (m, whole) -> isPrivate(m, whole, true));
        }
        out = hide(STREET, out, "[address]", (m, whole) -> !isMemory(m, whole));
        out = POSTCODE.matcher(out).replaceAll("[address]");
        return hide(SIX_DIGITS, out, "[address]", PiiGuard::isCode);
    }

    private static String hide(Pattern what, String text, String mark, BiPredicate<MatchResult, String> isPrivate) {
        return what.matcher(text).replaceAll(m -> Matcher.quoteReplacement(isPrivate.test(m, text) ? mark : m.group()));
    }

    /**
     * True when the text still carries an email or a long number. Read line by line, so a list of
     * years or dates never adds up to one; and what cannot be decided is not held against an answer.
     * A number split over lines counts when the words before it say it is a phone or a card.
     */
    public static boolean containsContact(String text) {
        return text != null && (EMAIL.matcher(text).find()
                || text.lines().anyMatch(line -> NUMBERS.stream().anyMatch(n ->
                        n.matcher(line).results().anyMatch(m -> isPrivate(m, line, false))))
                || NUMBERS.stream().anyMatch(n -> n.matcher(text).results().anyMatch(m ->
                        m.group().indexOf('\n') >= 0 && !YEARS.matcher(m.group()).matches()
                                && saysPhoneOrCard(before(text, m.start())))));
    }

    private static boolean saysPhoneOrCard(String before) {
        return PHONE_NAME.matcher(before).find() || CARD_NAME.matcher(before).find();
    }

    /**
     * "1950 - 1985" is a working life and "2026-12-22" a day, not a phone number. "Aadhaar 2012 1999 2005"
     * is an ID. {@code whenUnsure} is the answer when the words around the number do not settle it.
     */
    private static boolean isPrivate(MatchResult number, String text, boolean whenUnsure) {
        String digits = number.group();
        if (digits.startsWith("+")) return true;
        String before = before(text, number.start());
        if (YEARS.matcher(digits).matches()) return CARD_WORD.matcher(before).find();
        if (saysPhoneOrCard(before)) return true;
        if (PAIRS.matcher(digits).matches()) {
            return !AGE_WORD.matcher(before).find()
                    && (whenUnsure || PHONE_WORD.matcher(before).find() || CARD_WORD.matcher(before).find());
        }
        String withoutDates = DATE.matcher(digits).replaceAll(" ");
        return withoutDates.equals(digits) || withoutDates.chars().filter(Character::isDigit).count() >= 7;
    }

    /** True for a PIN code or a one-time code, false for an amount. No PIN code ends in 000, and round amounts do. */
    private static boolean isCode(MatchResult number, String text) {
        String before = before(text, number.start(1));
        if (number.group(1).endsWith("000")) return false;
        if (CODE_WORD.matcher(before).find()) return true;
        if (AMOUNT_BEFORE.matcher(before).find()) return false;
        if (PLACE_BEFORE.matcher(before).find()) return true;
        return number.group(2).isEmpty() && !AMOUNT_AFTER.matcher(after(text, number.end())).find();
    }

    private static boolean isMemory(MatchResult address, String text) {
        if (!address.group().matches("(?s)" + YEAR + "\\s.*")) return false;
        String before = before(text, address.start());
        return YEAR_BEFORE.matcher(before).find()
                || MAYBE_YEAR_BEFORE.matcher(before).find() && MEMORY_AFTER.matcher(after(text, address.end())).find();
    }

    private static String before(String text, int start) {
        return text.substring(Math.max(0, start - 40), start);
    }

    private static String after(String text, int end) {
        return text.substring(end, Math.min(text.length(), end + 40));
    }
}
