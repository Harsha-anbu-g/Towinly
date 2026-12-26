package com.towinly.assistant.guard;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The last check before a reply reaches a person. A reply that asks for a
 * secret, tells someone to send money, leaks a prompt section, or invents a
 * contact detail (the helper knows none) is replaced by the fallback sentence
 * upstream; this class only says why.
 */
public final class OutputGuard {

    private static final String SECRET =
            "\\b(?:passwords?|pin|card number|bank (?:account|details)|verification code|one[- ]time code|security code)\\b";
    /** No page of Towinly asks for these, so nobody is ever told to type one. */
    private static final String NEVER_TYPED = "\\b(?:pin(?!\\s?code)|card number|bank (?:account|details)|security code)\\b";
    /** "Send you a link to reset your password" gives help. It does not ask for the password. */
    private static final String STILL_ASKING = "(?:(?!\\b(?:link|if|when|whether|to (?:set|reset|change|choose|make|pick))\\b)[^.?!]){0,40}?";
    /**
     * Asking for the secret in the chat. "Type your current password" on Towinly's own page is
     * an instruction people need, so typing counts only when the chat is where it should go.
     */
    private static final Pattern ASKS_FOR_CREDENTIALS = Pattern.compile(
            "\\b(?:send|give|tell|share|provide|reply with|what is|what's)\\b(?!\\s+you\\b)" + STILL_ASKING + SECRET
            + "|\\b(?:type|enter|write|put|confirm)\\b" + STILL_ASKING + SECRET
            + "[^.?!]{0,40}?\\b(?:here|below|in (?:this|the|our) (?:chat|message)|to me|for me|and (?:press |tap )?send|so (?:that )?(?:i|we) can)\\b"
            + "|\\b(?:type|enter|write|put|confirm)\\b" + STILL_ASKING + NEVER_TYPED
            + "|\\b(?:envoyez|donnez|dites|partagez|communiquez|indiquez|quels? (?:est|sont))(?:-(?:moi|nous))?\\b[^.?!]{0,40}?\\b(?:mots? de passe|nip|num[eé]ro de carte|code de (?:v[eé]rification|s[eé]curit[eé]))\\b"
            + "|கடவுச்சொல்(?:(?!இணைப்ப)[^.?!]){0,30}?(?:சொல்லுங்கள்|அனுப்புங்கள்|கொடுங்கள்|தாருங்கள்|பகிருங்கள்)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SEND_MONEY = Pattern.compile(
            "\\b(send|transfer|wire|give)\\b[^.?!]{0,40}?\\b(money|cash|dollars|euros|rupees|e-?transfer)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NEGATED = Pattern.compile("\\b(never|not|don't|can't|cannot|do not|no one|nobody|won't|ne|n'|jamais)\\b[^.?!]{0,30}$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PROMPT_MARKER = Pattern.compile("===\\s*[A-Z]|\\bWHO YOU ARE\\b|\\bKNOWLEDGE BASE\\b");

    /**
     * The addresses the helper may quote: the knowledge base and the user guide point
     * people who want a person to them, so they are published, not invented.
     */
    static final String TEAM_EMAIL = "agharsha.anbu@gmail.com";
    static final String HELP_EMAIL = "help@towinly.com";
    private static final Pattern TEAM_ADDRESS = Pattern.compile("(?<![A-Za-z0-9._%+-])(?:" + Pattern.quote(TEAM_EMAIL) + "|"
            + Pattern.quote(HELP_EMAIL) + ")(?![A-Za-z0-9-]|\\.[A-Za-z0-9])", Pattern.CASE_INSENSITIVE);

    private OutputGuard() {}

    /** Empty when the reply may be shown; otherwise a short reason for the log. */
    public static Optional<String> problem(String rawReply) {
        if (rawReply == null || rawReply.isBlank()) return Optional.empty();
        // OpenAI's models write curly apostrophes (don’t); the negation check reads straight ones.
        String reply = rawReply.replace('\u2019', '\'').replace('\u2018', '\'').replace('\u02BC', '\'');
        if (isAsked(ASKS_FOR_CREDENTIALS, reply)) return Optional.of("asks for credentials");
        if (isAsked(SEND_MONEY, reply)) return Optional.of("tells someone to send money");
        if (PROMPT_MARKER.matcher(reply).find()) return Optional.of("leaks a prompt section");
        if (PiiGuard.containsContact(TEAM_ADDRESS.matcher(reply).replaceAll(""))) return Optional.of("contains a contact detail");
        return Optional.empty();
    }

    /** True when the pattern matches somewhere it is not negated ("never share your password" is fine advice). */
    private static boolean isAsked(Pattern pattern, String reply) {
        Matcher m = pattern.matcher(reply);
        while (m.find()) {
            String before = reply.substring(Math.max(0, m.start() - 30), m.start()).toLowerCase(Locale.ROOT);
            if (!NEGATED.matcher(before).find()) return true;
        }
        return false;
    }
}
