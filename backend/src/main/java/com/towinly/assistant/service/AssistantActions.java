package com.towinly.assistant.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.common.enums.NeedCategory;
import com.towinly.common.enums.NeedUrgency;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns a proposal tool call into the one thing the app may ask the person to
 * confirm. The action's name is an app API function (src/api in the app); its
 * arguments are that function's input, built here from the model's JSON with a
 * whitelist of keys, every string sanitized and capped to the backend's own
 * limits, and every enum checked. The model cannot smuggle a key in, cannot
 * post for someone else, and cannot pass a value the write would reject.
 */
final class AssistantActions {

    static final String PROPOSE_CHECK_IN = "propose_check_in";
    static final String PROPOSE_HELP_REQUEST = "propose_help_request";
    private static final Set<String> PROPOSALS = Set.of(PROPOSE_CHECK_IN, PROPOSE_HELP_REQUEST);

    /** Same caps as NeedRequest, so the app's call cannot be refused for length. */
    private static final int MAX_TITLE = 200;
    private static final int MAX_DESCRIPTION = 2000;

    /** A street and its postcode leave two marks side by side; one set of words is enough. */
    private static final Pattern MARK = Pattern.compile("(?i)\\[(address|number|email)](?:[\\s,]*\\[\\1])*");

    private static final Map<String, Map<String, String>> LEFT_OUT = Map.of(
            "en", Map.of(
                    "address", "an address I will share in the chat",
                    "number", "a number I will share in the chat",
                    "email", "an email I will share in the chat"),
            "fr", Map.of(
                    "address", "une adresse que je donnerai dans la discussion",
                    "number", "un numéro que je donnerai dans la discussion",
                    "email", "un courriel que je donnerai dans la discussion"),
            "ta", Map.of(
                    "address", "உரையாடலில் நான் பகிரும் முகவரி",
                    "number", "உரையாடலில் நான் பகிரும் எண்",
                    "email", "உரையாடலில் நான் பகிரும் மின்னஞ்சல்"));

    private static final ObjectMapper JSON = new ObjectMapper();

    private AssistantActions() {}

    static boolean isProposal(String toolName) {
        return PROPOSALS.contains(toolName);
    }

    /** The app action for a proposal call, or empty for a read tool or an unusable proposal. */
    static Optional<AssistantService.Action> toAction(LlmReply.ToolCall call, String language) {
        return switch (call.name()) {
            case PROPOSE_CHECK_IN -> Optional.of(new AssistantService.Action("checkInToday", Map.of()));
            case PROPOSE_HELP_REQUEST -> helpRequest(call.arguments(), language);
            default -> Optional.empty();
        };
    }

    private static Optional<AssistantService.Action> helpRequest(String json, String language) {
        Map<String, Object> raw = parse(json);
        String title = text(raw.get("title"), MAX_TITLE, language);
        if (title.isBlank()) return Optional.empty();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("title", title);
        String description = text(raw.get("description"), MAX_DESCRIPTION, language);
        args.put("description", description.isBlank() ? null : description);
        args.put("category", oneOf(raw.get("category"), NeedCategory.class, NeedCategory.OTHER).name());
        args.put("urgency", oneOf(raw.get("urgency"), NeedUrgency.class, NeedUrgency.NORMAL).name());
        return Optional.of(new AssistantService.Action("postHelpRequest", args));
    }

    private static Map<String, Object> parse(String json) {
        try {
            Map<String, Object> m = JSON.readValue(json == null ? "{}" : json, new TypeReference<Map<String, Object>>() {});
            return m == null ? Map.of() : m;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String text(Object value, int max, String language) {
        if (value == null) return "";
        return PromptSanitizer.clean(inWords(value.toString(), language), max).replace('\n', ' ').replace('\r', ' ').trim();
    }

    /** The marks PiiGuard left where it took something out, as the words the person would use. */
    private static String inWords(String text, String language) {
        Map<String, String> words = LEFT_OUT.getOrDefault(language, LEFT_OUT.get("en"));
        String out = MARK.matcher(text).replaceAll(m -> " " + words.get(m.group(1).toLowerCase(Locale.ROOT)) + " ");
        return out.equals(text) ? text : out.replaceAll(" {2,}", " ").replaceAll(" ([.,;:!?)])", "$1").trim();
    }

    private static <E extends Enum<E>> E oneOf(Object value, Class<E> type, E fallback) {
        if (value == null) return fallback;
        try {
            return Enum.valueOf(type, value.toString().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
