package com.towinly.common.service;

import com.towinly.common.enums.UserRole;
import com.towinly.common.seed.DemoDataSeeder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Sends transactional email through Brevo's HTTPS API. We use the API (not SMTP)
 * because Railway — like most cloud hosts — blocks outbound SMTP ports, so a
 * normal mail server can never connect. When no API key is configured (local
 * dev) it logs the link instead of sending, so the app still works offline.
 * A send failure is logged but never thrown — it must not break signup.
 */
@Slf4j
@Service
public class EmailService {

    // Bounded timeouts, as in LlmClient and GeocodingService: a send runs on one
    // of the few OutsideCalls threads, so a hung Brevo call would hold up every
    // other mail and text. Read is roomier than geocoding's 3s (mail is not latency
    // critical) but still far short of holding a thread open.
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 10000;

    // Every demo address, lowercased once so the check is a set lookup.
    private static final Set<String> DEMO_ADDRESSES = DemoDataSeeder.DEMO_EMAILS.stream()
            .map(address -> address.toLowerCase(Locale.ROOT))
            .collect(Collectors.toUnmodifiableSet());

    private final RestClient brevo;

    private final String apiKey;
    private final String fromEmail;
    private final String fromName;
    private final boolean configured;

    // Spring constructor. @Autowired disambiguates it from the package-private
    // test constructor below.
    @Autowired
    public EmailService(@Value("${app.mail.brevo-api-key:}") String apiKey,
                        @Value("${app.mail.from:}") String fromEmail,
                        @Value("${app.mail.from-name:Towinly}") String fromName) {
        this(apiKey, fromEmail, fromName, "https://api.brevo.com/v3");
    }

    // Test constructor: point the client at a local stub instead of the real Brevo.
    EmailService(String apiKey, String fromEmail, String fromName, String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
        factory.setReadTimeout(READ_TIMEOUT_MS);
        this.brevo = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.apiKey = apiKey;
        this.fromEmail = fromEmail;
        this.fromName = fromName;
        this.configured = apiKey != null && !apiKey.isBlank()
                && fromEmail != null && !fromEmail.isBlank();
    }

    /** Names the username and who it is for, because each link makes the account its own form asked for. */
    public void sendVerificationEmail(String to, String username, UserRole role, String verifyLink) {
        send(to, "Verify your Towinly email",
                "Welcome to Towinly!\n\n" +
                "This link makes the account with the username " + username + ", for " + whoItIsFor(role) + ".\n\n" +
                "Please confirm your email by opening this link:\n" +
                verifyLink + "\n\n" +
                "This link expires in 24 hours. If this is not the username you chose, or you didn't sign up, " +
                "please do not open it. You can ignore this email.");
    }

    private static String whoItIsFor(UserRole role) {
        return switch (role) {
            case HELPER -> "a helper";
            case FAMILY -> "family";
            case BOTH -> "an elder who also helps";
            default -> "an elder";
        };
    }

    /**
     * Sent when someone tries to sign up with an address that already has an
     * account. The person who typed it is told nothing (SEC-08: naming the clash
     * confirms who is a member), so this note to the real owner is the only way
     * a person who simply forgot they had an account learns what happened and
     * how to get back in.
     */
    public void sendAlreadyRegisteredEmail(String to, String loginLink) {
        send(to, "You already have a Towinly account",
                "Someone just tried to sign up with this email address.\n\n" +
                "You already have a Towinly account, so we did not make a second one.\n" +
                "You can log in here:\n" +
                loginLink + "\n\n" +
                "If you forgot your password, choose \"Forgot password\" on that page.\n" +
                "If this was not you, you can ignore this email. Nothing has changed.");
    }

    /** Sent when a first Google sign-in replaces the password the account had. */
    public void sendGoogleLinkedEmail(String to, boolean choseNewPassword) {
        String whatHappened = choseNewPassword
                ? "To keep it safe, the old password no longer works and we signed out other devices.\n" +
                  "The new password you just chose works from now on.\n\n"
                : "To keep it safe, we removed the old password and signed out other devices.\n" +
                  "To use a password again, choose \"Forgot password\" on the log in page and set a new one.\n\n";
        send(to, "You now sign in to Towinly with Google",
                "Your Towinly account is now linked to Google.\n\n" +
                whatHappened +
                "If this was not you, please set a new password now and write to us.");
    }

    /** Sent whenever a password was set, changed or reset, so the owner can stop somebody else who did it. */
    public void sendPasswordChangedEmail(String to, String forgotPasswordLink) {
        send(to, "Your Towinly password was changed",
                "The password for your Towinly account was just changed.\n\n" +
                "If this was you, there is nothing more to do.\n\n" +
                "If this was not you:\n" +
                "1. Use \"Forgot password\" at once to choose a new password:\n" +
                forgotPasswordLink + "\n" +
                "2. Then write to help@towinly.com.");
    }

    public void sendPasswordResetEmail(String to, String resetLink) {
        send(to, "Reset your Towinly password",
                "We received a request to reset your Towinly password.\n\n" +
                "Open this link to choose a new password:\n" +
                resetLink + "\n\n" +
                "This link expires in 1 hour. If you didn't request this, you can ignore this email.");
    }

    /**
     * The single door mail leaves Towinly through, so the demo guard below can be
     * the first thing that happens on every send path. Returns true only when
     * Brevo accepted the message.
     *
     * Package-private: the tests call it directly, nothing outside this package does.
     */
    boolean send(String to, String subject, String textContent) {
        if (isDemoAddress(to)) {
            // elder@gmail.com and helper@gmail.com are real mailboxes belonging to
            // people who are not users, and the demo logins ship in the frontend
            // bundle. Sending there would aim Towinly at a stranger's inbox, and the
            // bounces would suspend the Brevo sender that signup verification and
            // password reset both depend on. Refuse before touching the client.
            log.warn("Refusing to send \"{}\" — the address belongs to a demo account", subject);
            return false;
        }
        if (!configured) {
            // Dev convenience: no API key configured, so surface the message in logs.
            log.info("Mail not configured — would send \"{}\" to {}:\n{}", subject, to, textContent);
            return false;
        }
        try {
            Map<String, Object> body = Map.of(
                "sender", Map.of("name", fromName, "email", fromEmail),
                "to", List.of(Map.of("email", to)),
                "subject", subject,
                "textContent", textContent
            );
            brevo.post()
                    .uri("/smtp/email")
                    .header("api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Sent \"{}\"", subject);
            return true;
        } catch (Exception e) {
            // A mail outage must never fail the signup — the account is created and
            // the user can request a fresh link later via "resend". Log and move on.
            log.error("Failed to send \"{}\": {}", subject, e.getClass().getSimpleName());
            return false;
        }
    }

    /** True for any seeded demo account, whatever the casing or surrounding spaces. */
    static boolean isDemoAddress(String to) {
        if (to == null) return false;
        return DEMO_ADDRESSES.contains(to.trim().toLowerCase(Locale.ROOT));
    }
}
