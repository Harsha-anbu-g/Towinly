package com.towinly.common.words;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The sentences the server answers with, in the reader's language. Every one is written in
 * English where it is used, and words/refusals.json holds the same sentence in French and Tamil.
 *
 * <p>A few stay in English on purpose, because the website and the app recognise them by their
 * words: the SOS answers and "Trust level too low to message". ServerWordsTest names them.
 */
public final class ServerWords {

    private static final String RESOURCE = "words/refusals.json";
    private static final String VALUE = "{value}";
    private static final String WHEN = "{when}";
    private static final String DATE = "{date}";
    private static final String OWNER = "{owner}";
    private static final String NAME = "{name}";
    private static final Pattern BLANK = Pattern.compile("\\{(value|when|date|owner|name)}");

    record Sentence(String en, String fr, String ta) {
        String in(String language) {
            return "fr".equals(language) ? fr : ta;
        }
    }

    private record Known(Pattern english, Sentence sentence) {}

    private static final List<Known> KNOWN = load().stream()
            .sorted(Comparator.comparingInt((Sentence s) -> s.en().length()).reversed())
            .map(s -> new Known(patternOf(s.en()), s))
            .toList();

    private ServerWords() {}

    /**
     * The language of an Accept-Language header: "fr" or "ta" when the first choice is one of
     * those, English otherwise. The browser and the app send the language the person picked,
     * not just the device's.
     */
    public static String languageOf(String acceptLanguage) {
        if (acceptLanguage == null) return "en";
        String first = acceptLanguage.split(",", 2)[0].trim().toLowerCase(Locale.ROOT);
        if (first.startsWith("fr")) return "fr";
        if (first.startsWith("ta")) return "ta";
        return "en";
    }

    /** The same words in that language, or the English ones when any part of them is unknown. */
    public static String in(String language, String english) {
        if (english == null || !("fr".equals(language) || "ta".equals(language))) return english;
        StringBuilder said = new StringBuilder();
        int at = 0;
        while (at < english.length()) {
            Matcher next = nextKnown(english, at);
            if (next == null) return english;
            if (at > 0) said.append(' ');
            said.append(sentenceAt(next, language));
            at = next.end() + 1;
        }
        return said.toString();
    }

    static List<Sentence> load() {
        try (InputStream file = new ClassPathResource(RESOURCE).getInputStream()) {
            return Arrays.asList(new ObjectMapper().readValue(file, Sentence[].class));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + RESOURCE, e);
        }
    }

    private static Pattern patternOf(String english) {
        String quoted = Pattern.quote(english)
                .replace(VALUE, "\\E(?<value>\\S+?)\\Q")
                .replace(WHEN, "\\E(?<when>.+)\\Q")
                .replace(DATE, "\\E(?<date>\\d{1,2} \\p{L}+)\\Q")
                .replace(OWNER, "\\E(?<owner>.+?)\\Q");
        int again = quoted.indexOf(NAME) + NAME.length();
        boolean named = again >= NAME.length();
        if (named) {
            quoted = (quoted.substring(0, again) + quoted.substring(again).replace(NAME, "\\E\\k<name>\\Q"))
                    .replace(NAME, "\\E(?<name>.+?)\\Q");
        }
        return Pattern.compile(quoted + "(?<stop>\\.?)" + (named ? "$" : "(?= |$)"));
    }

    private static Matcher nextKnown(String english, int at) {
        for (Known known : KNOWN) {
            Matcher m = known.english().matcher(english).region(at, english.length());
            if (m.lookingAt()) return m;
        }
        return null;
    }

    private static String sentenceAt(Matcher found, String language) {
        Sentence sentence = KNOWN.stream()
                .filter(k -> k.english() == found.pattern()).findFirst().orElseThrow().sentence();
        // Filled in one pass: what somebody typed may itself hold a blank's name.
        String words = BLANK.matcher(sentence.in(language)).replaceAll(blank -> {
            String said = found.group(blank.group(1));
            return Matcher.quoteReplacement("date".equals(blank.group(1)) ? dateIn(language, said) : said);
        });
        return words + found.group("stop");
    }

    private static String dateIn(String language, String english) {
        String[] parts = english.split(" ");
        return Arrays.stream(Month.values())
                .filter(m -> m.getDisplayName(TextStyle.FULL, Locale.UK).equals(parts[1]))
                .findFirst()
                .map(m -> dayAndMonth(language, parts[0], m))
                .orElse(english);
    }

    private static String dayAndMonth(String language, String day, Month month) {
        String name = month.getDisplayName(TextStyle.FULL, Locale.forLanguageTag(language));
        if ("ta".equals(language)) return name + " " + day;
        return ("1".equals(day) ? "1er" : day) + " " + name;
    }
}
