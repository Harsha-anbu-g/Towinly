package com.towinly.assistant.guard;

import java.util.List;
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

    private static final String GAP = "[\\s\\p{Z}\\p{Pd}\\p{Cf}\\u2212()._*|~\\u2022\\u00B7]*+";
    private static final String APART = "\\s?[/,:;]\\s?";
    private static final String MONEY = "\\p{Sc}";

    static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    /** Numbers a person could be reached or charged on, in any script and however they are spaced out. */
    private static final List<Pattern> NUMBERS = List.of(
            // 514/555-0199. A date such as 12/22/2026 has no three digits before a slash, so it stays.
            Pattern.compile("(?<![\\p{Nd}" + MONEY + "])\\p{Nd}{3}" + APART + "\\p{Nd}{3}[\\s\\p{Z}\\p{Pd}./,:;]*\\p{Nd}{4}(?!\\p{Nd})"),
            // 98765/43210 and 044/2345/6789, the way numbers are written in India.
            Pattern.compile("(?<!\\p{Nd})\\p{Nd}{5}" + APART + "\\p{Nd}{5}(?!\\p{Nd})"),
            Pattern.compile("(?<!\\p{Nd})0\\p{Nd}{1,4}" + APART + "\\p{Nd}{3,4}" + APART + "\\p{Nd}{4}(?!\\p{Nd})"),
            // A card, 4111,1111,1111,1111, and a nine-digit number, 123,456,789, but not a list of years or a price.
            Pattern.compile("(?<!\\p{Nd})(?!(?:19|20)\\d{2})\\p{Nd}{4}(?:" + APART + "\\p{Nd}{4}){3}(?!\\p{Nd})"),
            Pattern.compile("(?<![\\p{Nd}," + MONEY + "])(?<!" + MONEY + "\\s)\\p{Nd}{3},\\p{Nd}{3},\\p{Nd}{3}(?![\\p{Nd},])"),
            // 5,1,4,5,5,5,0,1,9,9. Ten or more, so counting from 1 to 7 stays.
            Pattern.compile("\\p{Nd}(?:\\s?,\\s?\\p{Nd}){9,}+"),
            // Seven or more digits. The possessive loop matters: without it a long run overflows the stack.
            Pattern.compile("\\+?\\p{Nd}(?:" + GAP + "\\+?\\p{Nd}){6,}+"));
    private static final Pattern YEARS = Pattern.compile("(?:19|20)\\d{2}\\s*[\\p{Pd}\\u2212]\\s*(?:19|20)\\d{2}");
    private static final Pattern POSTCODE = Pattern.compile("(?i)\\b[a-z]\\d[a-z][\\s\\p{Z}\\p{Pd}]?\\d[a-z]\\d\\b"
            // An Indian PIN code: "Chennai - 600 001" or "PIN 600001".
            + "|\\bpin(?:\\s?code)?\\s*[:\\p{Pd}]?\\s*[1-8]\\d{2}\\s?\\d{3}\\b"
            + "|(?<=\\p{L}{3})\\s?\\p{Pd}\\s?[1-8]\\d{2}\\s?\\d{3}\\b");
    private static final String NOT_A_STREET_NAME = "(?!(?:on|in|the|my|down|up|across|along|near|past|by|of|a|at|from|this"
            + "|i|we|you|he|she|they|it|do|does|did|not|no|never|still|cannot|can't|can’t|don't|don’t|min|mins|different|same|other"
            + "|our|your|and|or|to|with|for|until|till|before|after|since|is|are|was|can|could|will|who|more"
            + "|years?|months?|weeks?|days?|hours?|minutes?|points?|times|km|kilomet(?:er|re)s?|miles?|blocks?|stops?|doors?"
            + "|people|persons?|friends?|helpers?|kids?|children|visits?|rides?|trips?|meals?|cats?|dogs?)\\b)";
    /** "12 Elm St", "4500 rue Saint-Denis", "23, Anna Salai". Words such as "on my street" are not an address. */
    private static final Pattern STREET = Pattern.compile("(?iu)(?<!\\b(?:room|bus|line|route|ward|gate|floor|platform)\\s)\\b\\d{1,6}[a-z]?,?\\s+(?:"
            + "(?:" + NOT_A_STREET_NAME + "[\\p{L}\\d'’.-]+\\s+){1,3}"
            + "(?:street|st|avenue|ave|road|rd|boulevard|blvd|lane|crescent|cres|drive|court|terrace|salai|nagar"
            + "|(?-i:Ct|Way|Place))\\b\\.?"
            // Written as a name, "8 Doors Lane" or "7 Park Circle", nothing in it is an everyday word.
            + "|(?-i:(?:\\p{Lu}[\\p{L}'’.-]+\\s+){1,3}(?:Street|St|Avenue|Ave|Road|Rd|Lane|Drive|Dr|Court|Square|Circle|Trail)\\b\\.?)"
            + "|the\\s+esplanade\\b"
            + "|(?:rue|avenue|boulevard|chemin)\\s+[\\p{L}\\d'’.-]+(?:\\s+\\p{Lu}[\\p{L}'’.-]+)?"
            + "|(?<=\\b\\d{3,5}\\s)" + NOT_A_STREET_NAME + "\\p{L}{4,}\\s+(?:west|east)\\b"
            + "|" + NOT_A_STREET_NAME + "(?-i:\\p{Lu}[\\p{L}'’-]+\\s+(?:West|East|North|South|Ouest|Est|W|E))\\b)");

    private PiiGuard() {}

    public static String redact(String text) {
        if (text == null) return "";
        String out = EMAIL.matcher(text).replaceAll("[email]");
        for (Pattern number : NUMBERS) {
            out = number.matcher(out).replaceAll(m -> Matcher.quoteReplacement(isYears(m.group()) ? m.group() : "[number]"));
        }
        out = STREET.matcher(out).replaceAll("[address]");
        return POSTCODE.matcher(out).replaceAll("[address]");
    }

    /** True when the text still carries an email or a long number. */
    public static boolean containsContact(String text) {
        return text != null && (EMAIL.matcher(text).find()
                || NUMBERS.stream().anyMatch(n -> n.matcher(text).results().anyMatch(m -> !isYears(m.group()))));
    }

    /** "1950 - 1985" is a working life, not a phone number. */
    private static boolean isYears(String number) {
        return YEARS.matcher(number).matches();
    }
}
