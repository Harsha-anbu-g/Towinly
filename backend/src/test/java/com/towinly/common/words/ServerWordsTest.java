package com.towinly.common.words;

import com.towinly.common.dto.ErrorResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ServerWordsTest {

    private static final String LITERAL = "\"(?:[^\"\\\\]|\\\\.)*\"";
    private static final String TEXT = "(" + LITERAL + "(?:\\s*\\+\\s*" + LITERAL + ")*)";

    /** The website and the app recognise these by their English words. */
    private static final Set<String> RECOGNISED_BY_THE_CLIENTS = Set.of(
            "Your SOS is still being sent. If no one calls you back, please call them or your local emergency number.",
            "Your alert was already sent. If no one has called you back, please call them or your local emergency number.",
            "You have sent several alerts this hour. Please call your emergency contact directly.",
            "You have pressed SOS many times. Please call your local emergency number.",
            "Trust level too low to message");

    /** Read by the team, whose pages are in English, or by a developer in a log. */
    private static final Set<String> NOT_FOR_MEMBERS = Set.of(
            "Demo seeding is disabled on this server (APP_DEMO_SEED_ENABLED=false)",
            "Demo reset is disabled on this server (APP_DEMO_RESET_ENABLED=false)",
            "This password is set on the server. Please change it there.",
            "You can't suspend an admin account.",
            "You can't delete your own admin account.",
            "You can't delete another admin account.",
            "JWT_SECRET must be at least 32 characters",
            "SHA-256 is always available",
            "SHA-256 is unavailable",
            "side must be 'family' or 'elder'",
            "Unknown code type: ",
            "Cannot read ");

    private static Map<String, String> sources() throws IOException {
        Map<String, String> sources = new TreeMap<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                sources.put(file.getFileName().toString(), Files.readString(file));
            }
        }
        return sources;
    }

    private static String spoken(String text) {
        StringBuilder all = new StringBuilder();
        Matcher m = Pattern.compile(LITERAL).matcher(text);
        while (m.find()) all.append(m.group(), 1, m.group().length() - 1);
        return all.toString().translateEscapes();
    }

    private static Set<String> found(String regex, Iterable<String> sources) {
        Set<String> out = new TreeSet<>();
        for (String source : sources) {
            Matcher m = Pattern.compile(regex).matcher(source);
            while (m.find()) out.add(spoken(m.group(1)));
        }
        return out;
    }

    @Test
    void everySentenceAMemberCanBeRefusedWith_isWrittenInFrenchAndTamil() throws IOException {
        Map<String, String> sources = sources();
        Set<String> sentences = new TreeSet<>();
        sentences.addAll(found("(?:IllegalStateException|ForbiddenException|RateLimitException|ErrorResponse)\\(\\s*"
                + TEXT + "\\s*[,)]", sources.values()));
        sentences.addAll(found("@\\w+\\([^\\n]*message = " + TEXT, sources.values()));
        sentences.addAll(found("(?:SAFE_MESSAGES\\.put\\(\\s*" + LITERAL + "|DUPLICATE_MESSAGES[^;]*?" + LITERAL + ")\\s*,\\s*" + TEXT,
                List.of(sources.get("GlobalExceptionHandler.java"))));
        sentences.addAll(found("refuse\\(ex, \\d+, " + TEXT, sources.values()));
        for (String source : sources.values()) {
            Matcher used = Pattern.compile("(?<!IllegalArgument)Exception\\((?:\\w+\\.)?([A-Z][A-Z_]+)[,)]").matcher(source);
            while (used.find()) {
                String constant = used.group(1);
                sentences.addAll(found("String " + constant + "\\s*=\\s*" + TEXT + ";",
                        source.contains("String " + constant) ? List.of(source) : sources.values()));
            }
        }
        sentences.removeAll(NOT_FOR_MEMBERS);
        assertThat(sentences).hasSizeGreaterThan(180).containsAll(RECOGNISED_BY_THE_CLIENTS);
        sentences.removeAll(RECOGNISED_BY_THE_CLIENTS);

        assertThat(sentences).filteredOn(s -> ServerWords.in("fr", s).equals(s) || ServerWords.in("ta", s).equals(s))
                .isEmpty();
    }

    @Test
    void whatTheClientsRecogniseStaysInEnglish() {
        assertThat(RECOGNISED_BY_THE_CLIENTS).allMatch(s -> ServerWords.in("fr", s).equals(s) && ServerWords.in("ta", s).equals(s));
    }

    @Test
    void theSameBlanksAndTheRightAlphabetInEveryLanguage() {
        assertThat(ServerWords.load()).allSatisfy(s -> {
            for (String blank : List.of("{value}", "{when}", "{date}", "{owner}", "{name}")) {
                assertThat(s.fr().contains(blank)).isEqualTo(s.en().contains(blank));
                assertThat(s.ta().contains(blank)).isEqualTo(s.en().contains(blank));
            }
            assertThat(s.ta()).containsPattern("\\p{IsTamil}");
            assertThat(s.fr()).doesNotContainPattern("\\p{IsTamil}");
        });
        assertThat(ServerWords.load().stream().map(ServerWords.Sentence::en)).doesNotHaveDuplicates();
    }

    @Test
    void theDayTheBoxOpensAgainIsWrittenTheirWay() {
        String frozen = "You changed your password recently. For your safety your Sealed box stays shut until 1 August. "
                + "If that was not you, tell us straight away.";

        assertThat(ServerWords.in("fr", frozen)).startsWith("Vous avez changé votre mot de passe récemment. ")
                .contains("jusqu'au 1er août.");
        assertThat(ServerWords.in("ta", frozen)).startsWith("சமீபத்தில் உங்கள் கடவுச்சொல்லை மாற்றினீர்கள். ")
                .contains("ஆகஸ்ட் 1 வரை");
    }

    @Test
    void severalProblemsAndAnAddressToWriteToAreAllTranslated() {
        assertThat(ServerWords.in("fr", "Please give it a name. Please choose who should see this."))
                .isEqualTo("Donnez-lui un nom. Choisissez qui doit voir ceci.");
        assertThat(ServerWords.in("fr", "This box was passed on to the people it was meant for, so it cannot be opened here "
                + "any more. If you need to talk to somebody about it, write to box@example.org."))
                .endsWith("écrivez à box@example.org.");
        assertThat(ServerWords.in("fr", "Please use 100 characters or fewer.")).isEqualTo("Utilisez 100 caractères ou moins.");
    }

    @Test
    void familyNewsIsTranslatedAroundTheNamesInIt() {
        assertThat(ServerWords.in("fr", "Pressed the SOS button and may need help right away."))
                .isEqualTo("A appuyé sur le bouton SOS et a peut-être besoin d'aide tout de suite.");
        assertThat(ServerWords.in("ta", "Has not been active on Towinly for 12 days. A check-in may help."))
                .startsWith("12 நாட்களாக");
        assertThat(ServerWords.in("fr", "Planned a reunion with old friends on 2027-02-03 at St. John's Hall, Room 2."))
                .isEqualTo("A prévu des retrouvailles avec de vieux amis le 2027-02-03. Lieu : St. John's Hall, Room 2.");
        assertThat(ServerWords.in("fr", "Ada Tremblay has asked Tom A. Reed to hold a key to their Sealed box. "
                + "That means one day, after they are gone, Tom A. Reed would be one of the people who can ask to open it. "
                + "Nobody can see what is inside it now."))
                .startsWith("Ada Tremblay a demandé à Tom A. Reed de garder").contains("Tom A. Reed serait l'une");
    }

    @Test
    void wordsItDoesNotKnowAreLeftWhole() {
        assertThat(ServerWords.in("fr", "Please give it a name. Quite unknown.")).isEqualTo("Please give it a name. Quite unknown.");
        assertThat(ServerWords.in("en", "Please give it a name")).isEqualTo("Please give it a name");
        assertThat(ServerWords.in("fr", null)).isNull();
    }

    @Test
    void aRefusalLeavesInTheLanguageOfTheRequest_withEverythingElseKept() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "fr-CA,fr;q=0.9");
        LocalDateTime when = LocalDateTime.of(2026, 5, 1, 9, 0);

        ErrorResponse said = (ErrorResponse) new RefusalsInTheirLanguage().beforeBodyWrite(
                new ErrorResponse("This isn't available right now.", 409, when, "code"),
                null, null, null, new ServletServerHttpRequest(request), null);

        assertThat(said).isEqualTo(new ErrorResponse("Ce n'est pas disponible pour le moment.", 409, when, "code"));
    }

    @Test
    void aNameThatLooksLikeABlankIsOnlyAName() {
        assertThat(ServerWords.in("fr", "Planned a first in-person meeting with {date}."))
                .isEqualTo("A prévu une première rencontre en personne avec {date}.");
        assertThat(ServerWords.in("ta", "{name} has set up a Sealed box, and chosen how many of their Keyholders would have "
                + "to agree to open it one day. Nobody can see what is inside it but them.")).startsWith("{name} ஒரு");
        assertThat(ServerWords.in("fr", "Planned a first in-person meeting with $1 \\ Tom."))
                .isEqualTo("A prévu une première rencontre en personne avec $1 \\ Tom.");
    }

    @Test
    void aReunionDayMayBeWrittenInWords() {
        assertThat(ServerWords.in("fr", "Planned a reunion with old friends. Day: Saturday at 2 pm. Place: Cafe at the Park."))
                .isEqualTo("A prévu des retrouvailles avec de vieux amis. Jour : Saturday at 2 pm. Lieu : Cafe at the Park.");
    }
}
