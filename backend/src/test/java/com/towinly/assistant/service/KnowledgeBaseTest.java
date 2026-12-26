package com.towinly.assistant.service;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** What the helper is taught about logging in is what AuthService and LoginRateLimiter really do. */
class KnowledgeBaseTest {

    private final String text;

    KnowledgeBaseTest() throws Exception {
        text = new ClassPathResource("assistant/knowledge.md").getContentAsString(StandardCharsets.UTF_8)
                .replaceAll("\\s+", " ");
    }

    @Test
    void theAccountExistsOnlyOnceTheEmailLinkIsOpened() {
        assertThat(text).doesNotContain("do NOT need to verify")
                .contains("there is no account yet")
                .contains("Your account is made when you open that link");
    }

    @Test
    void afterFiveWrongPasswords_thePersonWaitsFifteenMinutes() {
        assertThat(text).doesNotContain("Waiting a minute")
                .contains("After five wrong passwords, logging in is closed for 15 minutes");
    }

    @Test
    void thePhoneAppHasItsOwnButtonsForTheAccountAndTheCopy() {
        assertThat(text).contains("Account and data").contains("Send me a copy of my data").contains("Delete my account");
    }

    @Test
    void theWebsiteHasTheSameButtons_soNobodyIsToldToEmailInstead() {
        assertThat(text).contains("On the website, open your **Profile**").doesNotContain("On the website, email");
    }
}
