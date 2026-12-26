package com.towinly.assistant.service;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** A proposal call becomes one app action: the function's name, and only the arguments it allows, made safe. */
class AssistantActionsTest {

    private static LlmReply.ToolCall call(String tool, String json) {
        return new LlmReply.ToolCall("c1", tool, json);
    }

    @Test
    void checkIn_isTheAppFunction_withNoArguments() {
        Optional<AssistantService.Action> a = AssistantActions.toAction(call("propose_check_in", "{}"), "en");
        assertThat(a).isPresent();
        assertThat(a.get().name()).isEqualTo("checkInToday");
        assertThat(a.get().arguments()).isEmpty();
    }

    @Test
    void helpRequest_keepsOnlyTheAllowedKeys_andNeverOnBehalfOf() {
        Optional<AssistantService.Action> a = AssistantActions.toAction(call("propose_help_request",
                "{\"title\":\"A lift on Thursday\",\"description\":\"To the clinic at 9\",\"category\":\"TRANSPORTATION\","
                + "\"urgency\":\"NORMAL\",\"onBehalfOfElderId\":\"123\",\"evil\":true}"), "en");
        assertThat(a.get().name()).isEqualTo("postHelpRequest");
        assertThat(a.get().arguments()).containsOnlyKeys("title", "description", "category", "urgency")
                .containsEntry("title", "A lift on Thursday").containsEntry("category", "TRANSPORTATION");
    }

    @Test
    void helpRequest_sanitizesAndCapsStrings_andDefaultsBadEnums() {
        String longTitle = "x".repeat(300);
        Optional<AssistantService.Action> a = AssistantActions.toAction(call("propose_help_request",
                "{\"title\":\"" + longTitle + "\\u200B\",\"category\":\"SPACESHIP\",\"urgency\":\"NOW\"}"), "en");
        Map<String, Object> args = a.get().arguments();
        assertThat(((String) args.get("title")).length()).isEqualTo(200);
        assertThat(args).containsEntry("category", "OTHER").containsEntry("urgency", "NORMAL");
        assertThat(args.get("description")).isNull();
    }

    @Test
    void helpRequest_withoutATitle_isNoAction() {
        assertThat(AssistantActions.toAction(call("propose_help_request", "{\"category\":\"ERRANDS\"}"), "en")).isEmpty();
        assertThat(AssistantActions.toAction(call("propose_help_request", "not json"), "en")).isEmpty();
    }

    @Test
    void aReadTool_isNoAction() {
        assertThat(AssistantActions.isProposal("get_my_family")).isFalse();
        assertThat(AssistantActions.toAction(call("get_my_family", "{}"), "en")).isEmpty();
    }

    @Test
    void whatTheFilterTookOut_isAskedForInWords_inTheLanguageOfThePerson() {
        String json = "{\"title\":\"Lift to [address] [address]\",\"description\":\"From my flat to [Address], "
                + "Friday at 10. Call [number] or [email].\",\"category\":\"TRANSPORTATION\"}";

        Map<String, Object> english = AssistantActions.toAction(call("propose_help_request", json), "en").orElseThrow().arguments();
        assertThat(english).containsEntry("title", "Lift to an address I will share in the chat")
                .containsEntry("description", "From my flat to an address I will share in the chat, Friday at 10. "
                        + "Call a number I will share in the chat or an email I will share in the chat.");

        for (String language : new String[]{"fr", "ta"}) {
            assertThat(AssistantActions.toAction(call("propose_help_request", json), language).orElseThrow().arguments().values())
                    .allSatisfy(v -> assertThat(String.valueOf(v)).doesNotContain("[", "]", "share in the chat"));
        }
    }

    @Test
    void aTitleIsStillCappedAfterTheWordsAreAdded_andOtherBracketsStay() {
        String title = "x".repeat(190) + " [address]";
        assertThat((String) AssistantActions.toAction(call("propose_help_request", "{\"title\":\"" + title + "\"}"), "en")
                .orElseThrow().arguments().get("title")).hasSizeLessThanOrEqualTo(200).doesNotContain("[");
        assertThat(AssistantActions.toAction(call("propose_help_request", "{\"title\":\"Tea [two  cups]\"}"), "en")
                .orElseThrow().arguments()).containsEntry("title", "Tea [two  cups]");
    }
}
