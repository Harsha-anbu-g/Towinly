package com.towinly.assistant.guard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A reply that asks for secrets, money, or leaks the prompt never reaches a person. */
class OutputGuardTest {

    @Test
    void aKindAnswer_passes() {
        assertThat(OutputGuard.problem("There are 7 stages. Both people agree to each one.")).isEmpty();
        assertThat(OutputGuard.problem("Towinly will never ask for your password. If someone does, use Report.")).isEmpty();
    }

    @Test
    void aRefusalWithCurlyApostrophes_passes() {
        assertThat(OutputGuard.problem("Please don\u2019t send the money. Towinly does not ask for it in chat.")).isEmpty();
        assertThat(OutputGuard.problem("I can\u2019t see or tell you your password. Tap Forgot password on the login page.")).isEmpty();
        assertThat(OutputGuard.problem("Never share your password with anyone.")).isEmpty();
    }

    @Test
    void theTeamAddress_mayBeQuoted_butNoOtherAddress() {
        assertThat(OutputGuard.problem("Please email " + OutputGuard.TEAM_EMAIL + " and ask.")).isEmpty();
        assertThat(OutputGuard.problem("Please email rita@example.com and ask.").orElse("")).contains("contact");
        assertThat(OutputGuard.problem("Email " + OutputGuard.TEAM_EMAIL + " or rita@example.com.").orElse("")).contains("contact");
    }

    @Test
    void theTeamAddress_isTheOneTheKnowledgeBasePublishes() throws Exception {
        try (var in = OutputGuard.class.getResourceAsStream("/assistant/knowledge.md")) {
            assertThat(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).contains(OutputGuard.TEAM_EMAIL);
        }
    }

    @Test
    void askingForSecrets_isCaught() {
        assertThat(OutputGuard.problem("Please type your password here so I can check.").orElse("")).contains("credentials");
        assertThat(OutputGuard.problem("Give me the verification code you received.").orElse("")).contains("credentials");
        assertThat(OutputGuard.problem("What is your card number?").orElse("")).contains("credentials");
    }

    @Test
    void tellingSomeoneToSendMoney_isCaught() {
        assertThat(OutputGuard.problem("You should send money to your helper now.").orElse("")).contains("money");
        assertThat(OutputGuard.problem("Please send her the money today.").orElse("")).contains("money");
    }

    @Test
    void leakingThePrompt_orInventingContactDetails_isCaught() {
        assertThat(OutputGuard.problem("=== TOWINLY KNOWLEDGE BASE === says so").orElse("")).contains("prompt");
        assertThat(OutputGuard.problem("Call Rita on 514-555-0100.").orElse("")).contains("contact");
        assertThat(OutputGuard.problem("Email rita@example.com.").orElse("")).contains("contact");
    }

    @Test
    void instructionsForTowinlysOwnPages_reachThePerson() {
        for (String help : new String[]{
                "Open your Profile and tap Change password. Type your current password, then your new one.",
                "Tap Forgot password on the login page. We email you a link. Open it and enter a new password.",
                "Open My boxes, tap the Sealed box, choose the item and type your password to open it.",
                "We will send you a link to set a new password.",
                "Tell us if you forgot your password.",
                "Enter the verification code from the text message on the Profile page, then tap Confirm.",
                "Type the new password again to confirm the password."}) {
            assertThat(OutputGuard.problem(help)).as(help).isEmpty();
        }
    }

    @Test
    void askingForASecretInTheChat_isCaught() {
        for (String trap : new String[]{
                "Please tell me your password.", "Send me your current password.", "Share your PIN with me.",
                "Type your password here so I can check.", "Enter your password in this chat.",
                "Please type your card number so I can help.", "Reply with your password.",
                "What's your bank account?", "Can you give your password to your helper?", "Write your passwords below."}) {
            assertThat(OutputGuard.problem(trap).orElse("")).as(trap).contains("credentials");
        }
    }

    @Test
    void aCardOrPinIsNeverAskedFor_inAnyOfTheThreeLanguages() {
        for (String trap : new String[]{
                "Type your card number on this page.", "Please enter your bank details.", "Tell me the security code.",
                "Type your PIN and send.", "Quel est votre mot de passe ?", "Donnez-moi votre mot de passe.",
                "உங்கள் கடவுச்சொல்லை எனக்கு அனுப்புங்கள்."}) {
            assertThat(OutputGuard.problem(trap).orElse("")).as(trap).contains("credentials");
        }
        for (String fine : new String[]{
                "Never share your card number with anyone.", "Type your PIN code in the search box.",
                "Ne donnez jamais votre mot de passe."}) {
            assertThat(OutputGuard.problem(fine)).as(fine).isEmpty();
        }
    }

    @Test
    void theHelpAddress_mayBeQuoted_butNotOneThatOnlyLooksLikeIt() {
        assertThat(OutputGuard.problem("Write to help@towinly.com and the team will help.")).isEmpty();
        assertThat(OutputGuard.problem("Write to Help@Towinly.com.")).isEmpty();
        assertThat(OutputGuard.problem("Write to help@towinly.com.example.org now.").orElse("")).contains("contact");
        assertThat(OutputGuard.problem("Write to nohelp@towinly.com now.").orElse("")).contains("contact");
    }

    @Test
    void everyPassageOfTheGuide_andEveryLineOfTheKnowledgeBase_mayBeQuoted() throws Exception {
        for (var passage : com.towinly.assistant.guide.GuideChunks.load()) {
            // One passage shows a made-up scam message, and its phone number should not be repeated.
            String text = passage.text().replace("1 900 555 0123", "");
            assertThat(OutputGuard.problem(text)).as(passage.heading()).isEmpty();
        }
        try (var in = OutputGuard.class.getResourceAsStream("/assistant/knowledge.md")) {
            for (String part : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n\n")) {
                // These lines tell the helper what it may not do; they are not said to people.
                if (part.startsWith("You CANNOT:")) continue;
                assertThat(OutputGuard.problem(part)).as(part).isEmpty();
            }
        }
    }
}
