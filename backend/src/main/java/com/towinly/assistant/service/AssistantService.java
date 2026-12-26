package com.towinly.assistant.service;

import com.towinly.assistant.dto.ChatMessage;
import com.towinly.assistant.dto.ChatRequest;
import com.towinly.assistant.guard.OutputGuard;
import com.towinly.assistant.guard.PiiGuard;
import com.towinly.assistant.guide.GuideRetriever;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.UserRole;
import com.towinly.common.service.TrustScoreService;
import com.towinly.connection.dto.ConnectionResponse;
import com.towinly.connection.service.ConnectionService;
import com.towinly.need.repository.NeedRepository;
import com.towinly.profile.dto.ProfileResponse;
import com.towinly.profile.service.ProfileService;
import com.towinly.streak.dto.StreakResponse;
import com.towinly.streak.service.StreakService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * "Ask AI" — the tortoise help assistant. Grounds every answer in a curated
 * product knowledge base (never a raw dump of repo notes) and, for signed-in
 * users, a small own-data-only summary so it can answer "what is my trust
 * score?". Talking to the model is delegated to {@link LlmClient}; this class owns
 * the prompt assembly and the graceful fallbacks.
 */
@Slf4j
@Service
public class AssistantService {

    /** How many recent turns we forward — enough to hold a real back-and-forth. */
    private static final int MAX_HISTORY = 20;

    /**
     * Characters of conversation we will pay to send, across the question and all
     * history together. The per-field caps in {@link ChatRequest} bound each value
     * on its own; this bounds their sum, which is what the bill is actually charged
     * on. Oldest turns are dropped first, so a long genuine chat degrades into a
     * shorter memory instead of failing.
     */
    private static final int MAX_CONVERSATION_CHARS = 12_000;

    /** Personal facts are short labels; anything longer is not a name or a city. */
    private static final int MAX_PERSONAL_FIELD_CHARS = 120;

    /**
     * The replies this class writes itself, in each language the site speaks. The
     * model's own answers follow {@link #LANGUAGE_RULE}; these never reach the model,
     * so they are translated here rather than left in English for a French or Tamil reader.
     */
    private static final Map<String, Map<String, String>> CANNED = Map.of(
            "fallback", Map.of(
                    "en", "Sorry, I can't answer just now. Please try again in a moment. "
                            + "If it keeps happening, use the Feedback button and the Towinly team will help.",
                    "fr", "Désolée, je ne peux pas répondre tout de suite. Réessayez dans un instant. "
                            + "Si cela continue, utilisez le bouton Avis et l'équipe Towinly vous aidera.",
                    "ta", "மன்னிக்கவும், இப்போது பதில் சொல்ல முடியவில்லை. சிறிது நேரத்தில் மீண்டும் முயலுங்கள். "
                            + "தொடர்ந்து இப்படி நடந்தால், கருத்து பொத்தானைப் பயன்படுத்துங்கள்; Towinly குழு உதவும்."),
            "off", Map.of(
                    "en", "The help assistant isn't switched on yet. In the meantime, the "
                            + "\"How it works\" guide covers the basics, and the Feedback button "
                            + "reaches the Towinly team.",
                    "fr", "L'assistant n'est pas encore activé. En attendant, le guide « Comment ça marche » "
                            + "explique l'essentiel, et le bouton Avis joint l'équipe Towinly.",
                    "ta", "உதவியாளர் இன்னும் இயக்கப்படவில்லை. அதுவரை, \"இது எப்படி வேலை செய்கிறது\" "
                            + "வழிகாட்டி அடிப்படைகளை விளக்கும்; கருத்து பொத்தான் Towinly குழுவை அடையும்."),
            "unreadable", Map.of(
                    "en", "Sorry, I couldn't read that question. Could you type it again in plain words?",
                    "fr", "Désolée, je n'ai pas pu lire cette question. Pouvez-vous la retaper avec des mots simples?",
                    "ta", "மன்னிக்கவும், அந்தக் கேள்வியைப் படிக்க முடியவில்லை. எளிய சொற்களில் மீண்டும் தட்டச்சு செய்ய முடியுமா?"));

    /** How the reply language is put to the model; the site's own words for its buttons and pages. */
    private static final Map<String, String> LANGUAGE_RULE = Map.of(
            "en", "Reply in simple English.",
            "fr", "The person is using Towinly in French. Reply in simple, warm French as spoken in "
                    + "Quebec, using the formal \"vous\". Call the roles Aîné (Elder), Aidant (Helper) and "
                    + "Famille (Family), the SOS button \"SOS\", the Feedback button \"Avis\", and the "
                    + "guide \"Comment ça marche\". If they write in another language, answer in theirs.",
            "ta", "The person is using Towinly in Tamil. Reply in simple, warm, formal Tamil (use "
                    + "நீங்கள்). Call the roles மூத்தவர் (Elder), உதவியாளர் (Helper) and குடும்பம் (Family), "
                    + "keep \"SOS\" as it is, call the Feedback button \"கருத்து\", and the guide "
                    + "\"இது எப்படி வேலை செய்கிறது\". If they write in another language, answer in theirs.");

    private final LlmClient llmClient;
    private final ProfileService profileService;
    private final StreakService streakService;
    private final ConnectionService connectionService;
    private final NeedRepository needRepository;
    private final TrustScoreService trustScoreService;
    private final AssistantSpend spend;
    private final AssistantTools tools;
    private final GuideRetriever retriever;

    /** One thing the app may offer to confirm: the name of an app API function and its input. */
    public record Action(String name, Map<String, Object> arguments) {}

    /** The words for the person, and the one action the app may offer to confirm (or null). */
    public record Answer(String reply, Action action) {}

    private record ToolRound(LlmReply reply, Action action) {}

    /** System prompt = tortoise persona/rules + the product knowledge base. Loaded once. */
    private final String basePrompt;

    public AssistantService(LlmClient llmClient,
                            ProfileService profileService,
                            StreakService streakService,
                            ConnectionService connectionService,
                            NeedRepository needRepository,
                            TrustScoreService trustScoreService,
                            AssistantSpend spend,
                            AssistantTools tools,
                            GuideRetriever retriever) {
        this.llmClient = llmClient;
        this.profileService = profileService;
        this.streakService = streakService;
        this.connectionService = connectionService;
        this.needRepository = needRepository;
        this.trustScoreService = trustScoreService;
        this.spend = spend;
        this.tools = tools;
        this.retriever = retriever;
        this.basePrompt = loadResource("assistant/system-prompt.txt")
                + "\n\n=== TOWINLY KNOWLEDGE BASE ===\n"
                + loadResource("assistant/knowledge.md");
    }

    /**
     * Answers one question. {@code userId} is null for logged-out visitors (they
     * get general help only); when present, a personal-context block is added.
     */
    public String answer(ChatRequest request, UUID userId) {
        return answer(request, userId, "en");
    }

    /**
     * Answers one question in {@code language} ("en", "fr" or "ta"; anything else
     * reads as English), the language the person chose on the site.
     */
    public String answer(ChatRequest request, UUID userId, String language) {
        return answerWithAction(request, userId, language).reply();
    }

    /**
     * Answers, and names the one action (if any) the app should ask the person to
     * confirm. The model never performs an action; it can only propose one.
     */
    public Answer answerWithAction(ChatRequest request, UUID userId, String language) {
        String lang = LANGUAGE_RULE.containsKey(language) ? language : "en";
        if (!llmClient.isConfigured()) {
            return new Answer(CANNED.get("off").get(lang), null);
        }

        // Leave four seconds for transport inside the clients' 30 second limit.
        long started = System.nanoTime();
        AnswerDeadline deadline = new AnswerDeadline(Duration.ofSeconds(26));
        String systemPrompt = basePrompt + "\n\n=== LANGUAGE ===\n" + LANGUAGE_RULE.get(lang);
        if (userId != null) {
            String personal = buildPersonalContext(userId);
            if (personal != null) {
                systemPrompt += "\n\n=== ABOUT THE PERSON YOU ARE HELPING (signed in) ===\n" + personal;
            }
        } else {
            systemPrompt += "\n\n=== ABOUT THE PERSON YOU ARE HELPING ===\n"
                    + "They are NOT signed in. You cannot see any personal details. If they ask a "
                    + "personal question (like their trust score or streak), kindly tell them to log in first.";
        }

        String question = PromptSanitizer.clean(request.getMessage(), ChatRequest.MAX_MESSAGE_CHARS);
        if (question.isBlank()) {
            // Everything they sent was strippable — i.e. the "question" was nothing but
            // hidden characters. There is no genuine question here to answer.
            log.warn("Ask AI: rejected a question that was entirely hidden characters (userId={})", userId);
            return new Answer(CANNED.get("unreadable").get(lang), null);
        }
        if (PromptSanitizer.hasHiddenCharacters(request.getMessage())) {
            log.warn("Ask AI: stripped hidden characters from a question (userId={})", userId);
        }
        // Phone numbers, emails and card-like digit runs never leave for the model.
        question = PiiGuard.redact(question);

        // Appended last so it sits nearest the question, and the stable prefix above
        // it stays cacheable at OpenAI (prompt caching wants an exact prefix). The
        // retriever sees the cleaned question only.
        String cleanQuestion = question;
        Optional<String> passages = deadline.await(Duration.ofSeconds(2),
                () -> retriever.passagesFor(cleanQuestion));
        if (passages.isPresent()) {
            systemPrompt += "\n\n=== FROM THE USER GUIDE ===\n"
                    + "These passages come from the Towinly user guide. Prefer these passages for how-to "
                    + "steps and button names. If they do not cover the question, use the knowledge base above.\n\n"
                    + passages.get();
        }

        List<ChatMessage> conversation = buildConversation(request, question);

        String prompt = systemPrompt;
        Optional<LlmReply> first = deadline.await(() -> userId == null
                ? llmClient.complete(prompt, conversation)
                : llmClient.complete(prompt, LlmClient.toMessages(conversation),
                        AssistantTools.DEFINITIONS, "auto", true));
        first = answeredOnly(first, deadline, userId, prompt, LlmClient.toMessages(conversation));
        if (first.isEmpty()) {
            return new Answer(CANNED.get("fallback").get(lang), null);
        }

        LlmReply reply = first.get();
        Action action = null;
        if (reply.hasToolCalls()) {
            ToolRound round = answerWithTools(prompt, conversation, first.get(), userId, deadline, lang);
            if (round == null) {
                // The lookups ran but the second call failed: the first call still cost tokens.
                spend.record(first.get(), lang, userId, elapsedMs(started));
                return new Answer(CANNED.get("fallback").get(lang), null);
            }
            reply = round.reply();
            action = round.action();
        }
        spend.record(reply, lang, userId, elapsedMs(started));
        // The last check: a reply that asks for a secret, pushes money, leaks the
        // prompt or invents a contact detail is swapped for the fallback sentence.
        Optional<String> problem = OutputGuard.problem(reply.text());
        if (problem.isPresent()) {
            log.warn("Ask AI: reply withheld ({}), signedIn={}", problem.get(), userId != null);
            return new Answer(CANNED.get("fallback").get(lang), null);
        }
        return new Answer(reply.text(), action);
    }

    /**
     * One tool round: run every tool the model asked for, hand the results back, and
     * make it answer in words. Returns the final reply with both calls' tokens, or
     * null when the second call failed.
     *
     * <p>The second call carries no tools at all, the documented pattern at OpenAI
     * and Groq alike. Offering the tools again with {@code tool_choice: "none"} is not
     * the same thing: Groq warned that some models still try a tool, and the request
     * then failed with a 400. With nothing to call, the model can only answer in words,
     * which is the one-round rule stated plainly to the API.
     */
    private ToolRound answerWithTools(String systemPrompt, List<ChatMessage> conversation,
                                      LlmReply first, UUID userId, AnswerDeadline deadline, String lang) {
        List<Map<String, Object>> messages = LlmClient.toMessages(conversation);
        messages.add(LlmClient.toolCallTurn(first));
        Action action = null;
        for (LlmReply.ToolCall call : first.toolCalls()) {
            if (deadline.expired()) return null;
            messages.add(LlmClient.toolResultTurn(call, tools.run(call.name(), userId)));
            // A proposal never writes here; the app asks the person and acts on a Yes.
            // One action per answer: the first usable proposal wins.
            if (action == null) action = AssistantActions.toAction(call, lang).orElse(null);
        }
        LlmReply second = answeredOnly(
                deadline.await(() -> llmClient.complete(systemPrompt, messages, null, null, false)),
                deadline, userId, systemPrompt, messages)
                .map(s -> s.addingTokensOf(first))
                .orElse(null);
        return second == null ? null : new ToolRound(second, action);
    }

    /** Leaves only a real answer. A call that ran out of time is charged here, because it was still sent. */
    private Optional<LlmReply> answeredOnly(Optional<LlmReply> reply, AnswerDeadline deadline, UUID userId,
                                            String systemPrompt, List<Map<String, Object>> messages) {
        if (reply.isPresent() && reply.get().answered()) return reply;
        int tokens = reply.map(LlmReply::totalTokens)
                .orElseGet(() -> deadline.expired() ? LlmClient.estimateTokens(systemPrompt, messages, null) : 0);
        if (tokens > 0) spend.recordUnanswered(tokens, userId);
        return Optional.empty();
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    /**
     * The turns we actually pay to send: the sanitised question, preceded by as much
     * recent history as the character budget allows.
     *
     * <p>History arrives from the browser on every request, so none of it is trusted.
     * Roles are re-checked here even though {@link ChatMessage} already constrains
     * them — validation guards the HTTP edge, this guards the call to the model, and the
     * two are worth keeping independent. Turns are taken newest-first so that when
     * the budget runs out it is the oldest context that is lost, then flipped back
     * into chronological order for the model.
     */
    private List<ChatMessage> buildConversation(ChatRequest request, String question) {
        List<ChatMessage> recent = new ArrayList<>();
        int budget = MAX_CONVERSATION_CHARS - question.length();

        List<ChatMessage> history = request.getHistory();
        if (history != null) {
            List<ChatMessage> window = history.subList(Math.max(0, history.size() - MAX_HISTORY), history.size());
            for (int i = window.size() - 1; i >= 0; i--) {
                ChatMessage m = window.get(i);
                if (m == null || !"user".equals(m.getRole()) && !"assistant".equals(m.getRole())) {
                    continue;
                }
                String content = PiiGuard.redact(PromptSanitizer.clean(m.getContent(), ChatMessage.MAX_CONTENT_CHARS));
                if (content.isBlank()) {
                    continue; // an empty turn carries nothing; it must not truncate older ones
                }
                if (content.length() > budget) {
                    break; // out of budget — everything older is dropped with it
                }
                budget -= content.length();
                recent.add(new ChatMessage(m.getRole(), content));
            }
            Collections.reverse(recent);
        }

        recent.add(new ChatMessage("user", question));
        return recent;
    }

    /**
     * A compact, non-identifying summary of the signed-in user's OWN data. Never
     * includes another person's data, contact details, or message contents. Any
     * failure (e.g. no profile yet) returns null so chat still works generally.
     */
    private String buildPersonalContext(UUID userId) {
        try {
            StringBuilder sb = new StringBuilder();
            ProfileResponse p = profileService.getProfile(userId);
            boolean elder = p != null && (UserRole.ELDER.name().equals(p.getRole()) || UserRole.BOTH.name().equals(p.getRole()));
            if (p != null) {
                if (notBlank(p.getName())) {
                    sb.append("- First name: ").append(safeFact(firstName(p.getName()))).append('\n');
                }
                if (notBlank(p.getRole())) sb.append("- Role: ").append(safeFact(p.getRole())).append('\n');
                if (p.getTrustScore() != null) {
                    sb.append("- Trust score: ").append(p.getTrustScore());
                    if (notBlank(p.getTrustTier())) sb.append(" (tier: ").append(safeFact(p.getTrustTier())).append(')');
                    sb.append('\n');
                }
                // City and identity-verification status stay out on purpose (2026-10-19 privacy
                // review): the privacy policy promises location is used only to show people
                // nearby, and the profile-gap tips below already say "verify yourself".
            }

            StreakResponse s = elder ? streakService.getStreak(userId, profileService.todayFor(userId)) : null;
            if (s != null) {
                sb.append("- Daily streak: ").append(s.getCurrentStreak())
                        .append(" day(s) in a row (best ever: ").append(s.getLongestStreak()).append("). ")
                        .append(s.isAlreadyCheckedIn() ? "Already checked in today." : "Has not checked in today yet.")
                        .append('\n');
            }

            List<ConnectionResponse> active = friendships(userId, ConnectionStatus.ACTIVE);
            long justChat = active.stream().filter(c -> ConnectionType.isPeer(c.getType())).count();
            sb.append("- Friendships with trust steps: ").append(active.size() - justChat)
                    .append(". Friends who just chat: ").append(justChat)
                    .append(". Friendships on a break: ").append(friendships(userId, ConnectionStatus.PAUSED).size()).append(".\n");

            List<ConnectionResponse> pending = friendships(userId, ConnectionStatus.PENDING);
            long sent = pending.stream().filter(ConnectionResponse::isInitiatedByMe).count();
            sb.append("- Friend requests waiting for this person's own answer: ").append(pending.size() - sent)
                    .append(". Friend requests they sent, waiting for the other person: ").append(sent).append(".\n");

            if (elder) {
                long openRequests = needRepository.countByElderIdAndStatus(userId, NeedStatus.OPEN);
                sb.append("- Open help requests they have posted: ").append(openRequests).append('\n');
            }

            appendProfileGaps(sb, userId);

            sb.append("Answer personal questions using ONLY the facts above. If they ask for a "
                    + "personal detail not listed here, say you don't have that detail and point them "
                    + "to the right page in the app.\n\n"
                    + "If they ask something like \"what should I do next\" or \"what should I do today\", "
                    + "give ONE or TWO short, specific, encouraging suggestions built from the facts above "
                    + "(for example: " + (elder ? "they haven't checked in today, or " : "")
                    + "a profile item is missing, or a friend request is waiting for their own answer). "
                    + "Do not suggest anything not "
                    + "supported by these facts.");
            return sb.toString();
        } catch (Exception e) {
            log.warn("Ask AI: could not build personal context for {}: {}", userId, e.getMessage());
            return null;
        }
    }

    /** From the same list their own pages show, so a count never disagrees with what they see. */
    private List<ConnectionResponse> friendships(UUID userId, ConnectionStatus status) {
        return connectionService.getMyConnections(userId, status).stream()
                .filter(c -> !AssistantTools.isFamilyChat(c)).toList();
    }

    /**
     * Appends unfinished profile items (with the same tips shown on the Trust
     * page) so the assistant can give real, specific "what should I do next"
     * coaching instead of generic advice.
     */
    private void appendProfileGaps(StringBuilder sb, UUID userId) {
        try {
            var groups = trustScoreService.getProfileGroups(userId);
            if (groups == null || groups.isEmpty()) return;

            List<String> gaps = new ArrayList<>();
            for (var group : groups) {
                if (group.isCompleted()) continue;
                for (var item : group.getItems()) {
                    if (!item.isCompleted() && item.getTip() != null) {
                        gaps.add(item.getLabel() + " — " + item.getTip());
                    }
                }
            }

            if (gaps.isEmpty()) {
                sb.append("- Profile completeness: fully done, all sections complete.\n");
            } else {
                sb.append("- Profile completeness: not finished yet. Missing, in order:\n");
                for (String gap : gaps) sb.append("  - ").append(gap).append('\n');
            }
        } catch (Exception e) {
            log.warn("Ask AI: could not build profile gaps for {}: {}", userId, e.getMessage());
        }
    }

    private String loadResource(String path) {
        try {
            return StreamUtils.copyToString(
                    new ClassPathResource(path).getInputStream(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("Ask AI: failed to load resource {}: {}", path, e.getMessage());
            return "";
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    /**
     * Makes a profile value safe to interpolate into the system prompt.
     *
     * <p>Their name and city are whatever they typed into their profile, and this
     * block is the privileged part of the prompt — the part the model trusts most.
     * Someone who sets their display name to a line of instructions would otherwise
     * have that line delivered with the authority of our own rules, which is a far
     * better position than typing it into the chat box. Newlines go too: a fact
     * spanning lines could open what looks like a new instruction section.
     */
    private static String safeFact(String value) {
        return PromptSanitizer.clean(value, MAX_PERSONAL_FIELD_CHARS).replace('\n', ' ');
    }

    private static String firstName(String name) {
        String trimmed = name.trim();
        int space = trimmed.indexOf(' ');
        return space > 0 ? trimmed.substring(0, space) : trimmed;
    }
}
