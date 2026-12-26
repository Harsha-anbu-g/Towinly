package com.towinly.auth;

import com.jayway.jsonpath.JsonPath;
import com.towinly.account.AccountService;
import com.towinly.admin.AdminService;
import com.towinly.auth.dto.ChangePasswordRequest;
import com.towinly.auth.oauth.OneTimeCodeStore;
import com.towinly.auth.security.JwtUtil;
import com.towinly.auth.security.MailPauseLimiter;
import com.towinly.auth.service.AuthService;
import com.towinly.auth.service.GoogleLink;
import com.towinly.auth.service.PendingRegistrationCleanUp;
import com.towinly.common.entity.User;
import com.towinly.common.enums.SealedKind;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.common.exception.ForbiddenException;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.security.ExpiringKeyStore;
import com.towinly.common.service.EmailService;
import com.towinly.common.service.OutsideCalls;
import com.towinly.common.service.S3Service;
import com.towinly.common.service.TrustScoreService;
import com.towinly.emergency.service.SosService;
import com.towinly.notification.entity.PushToken;
import com.towinly.notification.repository.PushTokenRepository;
import com.towinly.notification.service.ExpoPushService;
import com.towinly.passon.dto.SealedItemRequest;
import com.towinly.passon.service.SealedBoxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "app.admin.email=auth-flows-admin@example.test",
        "app.admin.password=" + AuthFlowsDbTest.PASSWORD,
        "passon.sealed.master-key=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE="})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class AuthFlowsDbTest {

    static final String PASSWORD = "slow tortoise walks 41";
    private static final String NEW_PASSWORD = "quiet kettle sings 72";
    private static final String SUSPENDED = "This account is suspended. Please write to help@towinly.com.";
    private static final String SET_ON_THE_SERVER = "This password is set on the server. Please change it there.";

    @TestConfiguration
    static class CallsStraightAway {
        @Bean @Primary
        OutsideCalls outsideCallsInThisThread() {
            return new OutsideCalls(Runnable::run);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate sql;
    @Autowired UserRepository users;
    @Autowired PushTokenRepository pushTokens;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtUtil jwt;
    @Autowired AuthService authService;
    @Autowired GoogleLink googleLink;
    @Autowired OneTimeCodeStore codes;
    @Autowired MailPauseLimiter mailPause;
    @Autowired PendingRegistrationCleanUp cleanUp;
    @Autowired AccountService accounts;
    @Autowired AdminService admin;
    @Autowired SealedBoxService sealedBox;
    @Autowired TrustScoreService trustScores;
    @MockitoBean EmailService mail;
    @MockitoBean ExpoPushService push;
    @MockitoBean SosService sos;
    @MockitoBean S3Service storage;

    private final List<Integer> phonesPinged = new ArrayList<>();

    @BeforeEach
    void countThePhonesEachPushWouldReach() {
        doAnswer(call -> phonesPinged.add(pushTokens.findAllByUserId(call.getArgument(0)).size()))
                .when(push).sendToUser(any(), anyString(), anyString(), any());
    }

    // ---- passwords ----

    @Test
    void aFirstPasswordKeepsTheSealedBoxShutForSevenDays() {
        User rose = googleMember();
        UUID item = sealSomething(rose);

        authService.setPassword(rose.getId(), PASSWORD);

        assertThat(sealedBox.revealFrozenUntil(rose.getId())).isAfter(LocalDateTime.now().plusDays(6));
        assertThatThrownBy(() -> sealedBox.reveal(rose.getId(), item, PASSWORD))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aPasswordChosenInTheGoogleFormKeepsTheSealedBoxShutToo() {
        User rose = googleMember();
        rose.setSetupCompleted(false);
        users.save(rose);
        MockHttpServletResponse done = complete(googleCode(rose.getEmail()), "ELDER", name(), phone(), NEW_PASSWORD);

        assertThat(done.getStatus()).isEqualTo(200);
        assertThat(sealedBox.revealFrozenUntil(rose.getId())).isAfter(LocalDateTime.now().plusDays(6));
        assertThat(login(rose.getEmail(), NEW_PASSWORD).getStatus()).isEqualTo(200);
    }

    @Test
    void everyWayToANewPasswordTellsTheOwnerOnceByMailAndOnceOnThePhone() {
        User first = googleMember();
        giveAPhoneThatIsSignedIn(first);
        authService.setPassword(first.getId(), PASSWORD);
        verify(mail, times(1)).sendPasswordChangedEmail(eq(first.getEmail()), contains("/forgot-password"));

        User change = member(UserRole.ELDER);
        giveAPhoneThatIsSignedIn(change);
        changePassword(change, PASSWORD, NEW_PASSWORD);
        verify(mail, times(1)).sendPasswordChangedEmail(eq(change.getEmail()), contains("/forgot-password"));

        User reset = member(UserRole.ELDER);
        giveAPhoneThatIsSignedIn(reset);
        authService.resetPassword(resetLink(reset), NEW_PASSWORD);
        verify(mail, times(1)).sendPasswordChangedEmail(eq(reset.getEmail()), contains("/forgot-password"));

        assertThat(phonesPinged).containsExactly(1, 1, 1);
        for (User owner : List.of(first, change, reset)) {
            verify(push, times(1)).sendToUser(eq(owner.getId()), eq("Towinly"),
                    eq("Your password was changed. If this was not you, write to help@towinly.com."), any());
        }
    }

    @Test
    void aRefusedPasswordTellsNobody() {
        User rose = member(UserRole.ELDER);
        assertThatThrownBy(() -> changePassword(rose, "a wrong guess", NEW_PASSWORD));
        assertThatThrownBy(() -> authService.resetPassword(resetLink(rose), "short"));

        verify(mail, never()).sendPasswordChangedEmail(eq(rose.getEmail()), any());
        verify(push, never()).sendToUser(eq(rose.getId()), any(), any(), any());
    }

    @Test
    void phonesStopGettingMessagesAfterAResetAndAfterTheFirstGoogleSetUp() {
        User reset = member(UserRole.ELDER);
        giveAPhoneThatIsSignedIn(reset);
        authService.resetPassword(resetLink(reset), NEW_PASSWORD);
        assertThat(pushTokens.findAllByUserId(reset.getId())).isEmpty();

        User linked = member(UserRole.ELDER);
        giveAPhoneThatIsSignedIn(linked);
        googleLink.linkFinishedAccount(linked.getEmail(), "Rose");
        assertThat(pushTokens.findAllByUserId(linked.getId())).isEmpty();

        giveAPhoneThatIsSignedIn(linked);
        googleLink.linkFinishedAccount(linked.getEmail(), "Rose");
        assertThat(pushTokens.findAllByUserId(linked.getId())).hasSize(1);
    }

    @Test
    void aStrangerWhoAsksForAnotherLinkCannotEndTheOneInTheInbox() {
        User rose = member(UserRole.ELDER);
        forgot(rose.getEmail());
        String link = reload(rose).getPasswordResetToken();
        sql.update("update users set password_reset_expires_at = now() + interval '5 minutes' where id=?", rose.getId());

        forgot(rose.getEmail());
        assertThat(reload(rose).getPasswordResetToken()).isEqualTo(link);
        assertThat(reload(rose).getPasswordResetExpiresAt()).isBefore(LocalDateTime.now().plusMinutes(10));
        verify(mail, times(1)).sendPasswordResetEmail(eq(rose.getEmail()), contains(link));

        endThePause(rose.getEmail());
        forgot(rose.getEmail().toUpperCase());
        verify(mail, times(2)).sendPasswordResetEmail(eq(rose.getEmail()), contains(link));
        assertThat(reload(rose).getPasswordResetExpiresAt())
                .isCloseTo(LocalDateTime.now().plusHours(1), within(1, java.time.temporal.ChronoUnit.MINUTES));

        assertThat(post("/api/auth/reset-password", "{\"token\":\"%s\",\"newPassword\":\"%s\"}", link, NEW_PASSWORD).getStatus())
                .isEqualTo(200);
        assertThat(post("/api/auth/reset-password", "{\"token\":\"%s\",\"newPassword\":\"%s\"}", link, PASSWORD).getStatus())
                .isEqualTo(400);
        endThePause(rose.getEmail());
        forgot(rose.getEmail());
        assertThat(reload(rose).getPasswordResetToken()).isNotNull().isNotEqualTo(link);
    }

    @Test
    void anOpenResetLinkEndsWhenThePasswordChanges() {
        User rose = member(UserRole.ELDER);
        String link = resetLink(rose);

        changePassword(rose, PASSWORD, NEW_PASSWORD);

        assertThatThrownBy(() -> authService.resetPassword(link, PASSWORD)).hasMessageContaining("Invalid or expired");
    }

    @Test
    void eachKindOfMailAStrangerCanTriggerHasItsOwnPause() {
        User rose = member(UserRole.ELDER);
        forgot(rose.getEmail());
        assertThat(signUp(name(), rose.getEmail()).getStatus()).isEqualTo(200);
        signUp(name(), rose.getEmail());
        forgot(rose.getEmail());
        verify(mail, times(1)).sendAlreadyRegisteredEmail(eq(rose.getEmail()), any());
        verify(mail, times(1)).sendPasswordResetEmail(eq(rose.getEmail()), any());

        String waiting = name() + "@example.test";
        signUp(name(), waiting);
        assertThat(post("/api/auth/resend-verification", "{\"email\":\"%s\"}", waiting).getStatus()).isEqualTo(200);
        verify(mail, times(1)).sendVerificationEmail(eq(waiting), any(), any(), any());
    }

    @Test
    void thePasswordSetOnTheServerCannotBeChangedAnywhereElse() {
        User server = users.findByEmail("auth-flows-admin@example.test").orElseThrow();
        String before = server.getPasswordHash();

        assertRefusedOnTheServer(authed("/api/auth/change-password", server,
                "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}", PASSWORD, NEW_PASSWORD));
        assertRefusedOnTheServer(authed("/api/auth/set-password", server, "{\"newPassword\":\"%s\"}", NEW_PASSWORD));
        String link = UUID.randomUUID().toString();
        sql.update("update users set password_reset_token=?, password_reset_expires_at = now() + interval '1 hour' where id=?",
                link, server.getId());
        assertRefusedOnTheServer(post("/api/auth/reset-password",
                "{\"token\":\"%s\",\"newPassword\":\"%s\"}", link, NEW_PASSWORD));
        sql.update("update users set password_reset_token=null, password_reset_expires_at=null where id=?", server.getId());

        assertThat(forgot("Auth-Flows-Admin@example.test").getStatus()).isEqualTo(200);
        verify(mail, never()).sendPasswordResetEmail(eq(server.getEmail()), any());
        assertThat(reload(server).getPasswordResetToken()).isNull();
        assertThat(reload(server).getPasswordHash()).isEqualTo(before);
    }

    // ---- log-in ----

    @Test
    void aSuspendedMemberLearnsItOnlyAfterTheRightPassword() {
        User rose = member(UserRole.ELDER);
        admin.suspendUser(rose.getId());

        assertThat(login(rose.getUsername(), "a wrong guess").getStatus()).isEqualTo(400);
        MockHttpServletResponse told = login(rose.getUsername(), PASSWORD);
        assertThat(told.getStatus()).isEqualTo(403);
        assertThat(message(told)).isEqualTo(SUSPENDED);

        assertThatThrownBy(() -> googleLink.linkFinishedAccount(rose.getEmail(), "Rose"))
                .isInstanceOf(ForbiddenException.class).hasMessage(SUSPENDED);
        MockHttpServletResponse google = complete(googleCode(rose.getEmail()), "ELDER", name(), phone(), null);
        assertThat(google.getStatus()).isEqualTo(403);
        assertThat(message(google)).isEqualTo(SUSPENDED);
        assertThat(reload(rose).getPasswordHash()).isNotNull();
    }

    @Test
    void theLockAnswersTheSameForAMemberAndForNobody() {
        User rose = member(UserRole.ELDER);
        rose.setPhone(phone());
        users.save(rose);
        String nobody = name();

        List<String> member = answersToWrongPasswords(rose.getUsername());
        assertThat(member).isEqualTo(answersToWrongPasswords(nobody)).hasSize(7).last().asString().startsWith("429");
        assertThat(login(" " + rose.getUsername().toUpperCase() + " ", PASSWORD).getStatus()).isEqualTo(429);

        assertThat(answersToWrongPasswords(rose.getPhone())).isEqualTo(answersToWrongPasswords(phone()));
        assertThat(login(rose.getEmail(), PASSWORD).getStatus()).describedAs("the account itself is locked").isEqualTo(400);

        authService.resetPassword(resetLink(rose), NEW_PASSWORD);
        for (String spelling : List.of(rose.getUsername(), rose.getPhone(), rose.getEmail())) {
            assertThat(login(spelling, NEW_PASSWORD).getStatus()).isEqualTo(200);
        }
    }

    // ---- sign-up by email ----

    @Test
    void eachConfirmationLinkMakesTheAccountOfItsOwnForm() {
        String email = name() + "@example.test", owner = name(), stranger = name();
        register(owner, email, PASSWORD, "ELDER", null);
        register(stranger, email, NEW_PASSWORD, "FAMILY", null);
        verify(mail).sendVerificationEmail(eq(email), eq(owner), eq(UserRole.ELDER), any());
        assertThat(waitingFor(email)).isEqualTo(2);

        assertThat(verifyEmail(tokenOf(owner)).getStatus()).isEqualTo(200);

        assertThat(waitingFor(email)).isZero();
        assertThat(login(owner, PASSWORD).getStatus()).isEqualTo(200);
        assertThat(login(email, NEW_PASSWORD).getStatus()).isEqualTo(400);
        assertThat(users.findByEmail(email).orElseThrow().getRole()).isEqualTo(UserRole.ELDER);
    }

    @Test
    void aConfirmationLinkOpenedTwiceIsAnsweredAsASuccessWithoutLoggingIn() {
        String email = name() + "@example.test", username = name();
        signUp(username, email);
        String link = tokenOf(username);

        AtomicInteger good = new AtomicInteger();
        together(() -> good.addAndGet(verifyEmail(link).getStatus() == 200 ? 1 : 0),
                () -> good.addAndGet(verifyEmail(link).getStatus() == 200 ? 1 : 0));
        assertThat(good.get()).isEqualTo(2);
        MockHttpServletResponse again = verifyEmail(link);
        assertThat(again.getStatus()).isEqualTo(200);
        assertThat(text(again)).isEmpty();

        assertThat(verifyEmail(name()).getStatus()).isEqualTo(400);
        accounts.deleteOwnAccount(users.findByEmail(email).orElseThrow().getId());
        assertThat(verifyEmail(link).getStatus()).isEqualTo(400);
    }

    @Test
    void sendAgainRenewsTheLinkThatIsAlreadyInTheInbox() {
        String email = name() + "@example.test", username = name();
        signUp(username, email);
        String link = tokenOf(username);
        sql.update("update pending_registrations set expires_at = now() - interval '1 day' where email=?", email);
        endThePause(email);

        post("/api/auth/resend-verification", "{\"email\":\"%s\"}", email);

        verify(mail, times(2)).sendVerificationEmail(eq(email), eq(username), eq(UserRole.ELDER), contains(link));
        assertThat(verifyEmail(link).getStatus()).isEqualTo(200);
    }

    @Test
    void deadSignUpsAreRemoved() {
        String expired = name(), old = name(), recent = name();
        for (String username : List.of(expired, old, recent)) signUp(username, username + "@example.test");
        endsAgo(expired, 1);
        endsAgo(old, 8);
        endsAgo(recent, 6);

        assertThat(verifyEmail(tokenOf(expired)).getStatus()).isEqualTo(400);
        cleanUp.removeOldSignUps();

        assertThat(waitingFor(expired + "@example.test")).isZero();
        assertThat(waitingFor(old + "@example.test")).isZero();
        assertThat(waitingFor(recent + "@example.test")).isEqualTo(1);
    }

    @Test
    void onlyAdultsCanSignUp() {
        LocalDate eighteenToday = LocalDate.now(ZoneOffset.UTC).minusYears(18);
        String young = name();
        MockHttpServletResponse refused = register(young, young + "@example.test", PASSWORD, "HELPER", eighteenToday.plusDays(2));
        assertThat(refused.getStatus()).isEqualTo(400);
        assertThat(message(refused)).isEqualTo("Towinly is for people aged 18 and over.");
        assertThat(waitingFor(young + "@example.test")).isZero();

        assertThat(register(name(), name() + "@example.test", PASSWORD, "HELPER", eighteenToday).getStatus()).isEqualTo(200);
        assertThat(register(name(), name() + "@example.test", PASSWORD, "HELPER", null).getStatus()).isEqualTo(200);
    }

    @Test
    void aNewUsernameNeedsALetterAndAnOldOneWithoutStillLogsIn() {
        String digits = phone().substring(2);
        MockHttpServletResponse refused = signUp(digits, name() + "@example.test");
        assertThat(refused.getStatus()).isEqualTo(400);
        assertThat(message(refused)).isEqualTo("Your username needs at least one letter.");
        assertThat(message(complete(googleCode(name() + "@example.test"), "ELDER", digits, phone(), null)))
                .isEqualTo("Your username needs at least one letter.");

        User old = member(UserRole.ELDER);
        old.setUsername(digits);
        users.save(old);
        assertThat(login(digits, PASSWORD).getStatus()).isEqualTo(200);
    }

    // ---- Google ----

    @Test
    void anAccountMadeByEmailKeepsItsRoleAndNameAtTheFirstGoogleSignIn() {
        User rose = member(UserRole.BOTH);
        rose.setPhone(phone());
        users.save(rose);

        User linked = googleLink.linkFinishedAccount(rose.getEmail().toUpperCase(), "Rose Lee").orElseThrow();

        assertThat(linked.getId()).isEqualTo(rose.getId());
        User now = reload(rose);
        assertThat(now.getRole()).isEqualTo(UserRole.BOTH);
        assertThat(now.getUsername()).isEqualTo(rose.getUsername());
        assertThat(now.getPhone()).isEqualTo(rose.getPhone());
        assertThat(now.getPasswordHash()).isNull();
        assertThat(now.isSetupCompleted()).isTrue();
        assertThat(now.getTokenVersion()).isEqualTo(rose.getTokenVersion() + 1);
        verify(mail, times(1)).sendGoogleLinkedEmail(rose.getEmail(), false);
        assertThat(googleLink.linkFinishedAccount(name() + "@example.test", "Nobody")).isEmpty();
    }

    @Test
    void theFormFromBeforeTheChangeGivesTheSameResultAndSavesAMissingPhone() {
        User rose = member(UserRole.BOTH), owner = member(UserRole.ELDER);
        owner.setPhone(phone());
        users.save(owner);
        String code = googleCode(rose.getEmail()), free = phone();

        MockHttpServletResponse taken = complete(code, "HELPER", name(), owner.getPhone(), null);
        assertThat(taken.getStatus()).isEqualTo(400);
        assertThat(reload(rose).getPasswordHash()).isNotNull();
        MockHttpServletResponse done = complete(code, "HELPER", name(), free, null);
        assertThat(done.getStatus()).isEqualTo(200);

        User now = reload(rose);
        assertThat(now.getRole()).isEqualTo(UserRole.BOTH);
        assertThat(now.getUsername()).isEqualTo(rose.getUsername());
        assertThat(now.getPhone()).isEqualTo(free);
        assertThat(JsonPath.<String>read(text(done), "$.role")).isEqualTo("BOTH");

        assertThat(complete(googleCode(rose.getEmail()), "HELPER", name(), phone(), null).getStatus()).isEqualTo(200);
        assertThat(reload(rose).getPhone()).describedAs("a phone already saved stays").isEqualTo(free);
    }

    @Test
    void finishingWithGoogleRemovesTheWaitingSignUp() {
        String email = name() + "@example.test", username = name();
        signUp(username, email);

        assertThat(complete(googleCode(email), "ELDER", name(), phone(), null).getStatus()).isEqualTo(200);

        assertThat(waitingFor(email)).isZero();
    }

    @Test
    void oneSetUpCodeCannotTestAListOfNumbers() {
        User owner = member(UserRole.ELDER);
        owner.setPhone(phone());
        users.save(owner);
        String code = googleCode(name() + "@example.test");
        int told = 0;
        for (int i = 0; i < 8; i++) {
            if (message(complete(code, "ELDER", name(), owner.getPhone(), null)).contains("already registered")) told++;
        }
        assertThat(told).isEqualTo(5);
        assertThat(complete(code, "ELDER", name(), phone(), null).getStatus()).isEqualTo(400);
    }

    @Test
    void theGoogleAddressesAreLimitedLikeTheOtherLogIns() throws Exception {
        String ip = address();
        for (String path : List.of("/api/auth/oauth/exchange", "/api/auth/oauth/complete")) {
            int last = 0;
            for (int i = 0; i < 60 && last != 429; i++) {
                String body = "{\"code\":\"x\",\"onboardingToken\":\"x\",\"role\":\"ELDER\",\"phone\":\"1\",\"username\":\"abc\"}";
                last = mvc.perform(MockMvcRequestBuilders.post(path).with(r -> { r.setRemoteAddr(ip + path.length()); return r; })
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
            }
            assertThat(last).describedAs(path).isEqualTo(429);
        }
    }

    // ---- phone and ID ----

    @Test
    void aVerifiedIdStaysVerifiedAndTheExtraPhotoIsNotKept() {
        User nina = member(UserRole.HELPER);
        nina.setVerificationStatus(VerificationStatus.VERIFIED);
        nina.setIdDocumentUrl("https://files/old");
        users.save(nina);

        var answer = authService.verifyId(nina.getId(), "https://files/new");

        assertThat(answer.getVerificationStatus()).isEqualTo("VERIFIED");
        assertThat(reload(nina).getVerificationStatus()).isEqualTo(VerificationStatus.VERIFIED);
        assertThat(reload(nina).getIdDocumentUrl()).isEqualTo("https://files/old");
        verify(storage).deleteFile(nina.getId(), "https://files/new");
        verify(storage, never()).deleteFile(nina.getId(), "https://files/old");
    }

    @Test
    void sendingInAnIdBringsTheSavedScoreUpToDate() {
        User nina = member(UserRole.HELPER);
        sql.update("update users set trust_score = 99 where id=?", nina.getId());

        assertThat(authService.verifyId(nina.getId(), "https://files/new").getVerificationStatus())
                .isEqualTo("PENDING");

        assertThat(reload(nina).getTrustScore())
                .isEqualTo(trustScores.getMyScoreBreakdown(nina.getId()).getTotalScore());
    }

    // ---- helpers ----

    private static String name() {
        return "a" + UUID.randomUUID().toString().replace("-", "").substring(0, 15);
    }

    private static String phone() {
        return "+1514" + ThreadLocalRandom.current().nextInt(2_000_000, 10_000_000);
    }

    private static String address() {
        ThreadLocalRandom any = ThreadLocalRandom.current();
        return "10." + any.nextInt(250) + "." + any.nextInt(250) + "." + any.nextInt(250);
    }

    private User member(UserRole role) {
        String username = name();
        return users.save(User.builder().username(username).email(username + "@example.test")
                .passwordHash(passwordEncoder.encode(PASSWORD)).role(role).emailVerified(true).build());
    }

    private User googleMember() {
        String username = name();
        return users.save(User.builder().username(username).email(username + "@example.test")
                .authProvider("GOOGLE").setupCompleted(true).role(UserRole.ELDER).emailVerified(true).build());
    }

    private User reload(User user) {
        return users.findById(user.getId()).orElseThrow();
    }

    private void giveAPhoneThatIsSignedIn(User user) {
        pushTokens.save(PushToken.builder().user(user).token("ExponentPushToken[" + name() + "]")
                .platform("ios").updatedAt(LocalDateTime.now()).build());
    }

    private UUID sealSomething(User owner) {
        SealedItemRequest request = new SealedItemRequest();
        request.setLabel("Bank");
        request.setBody("The blue folder");
        request.setKindHint(SealedKind.PAPERS);
        return sealedBox.add(owner.getId(), request).id();
    }

    private void changePassword(User user, String current, String next) {
        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setCurrentPassword(current);
        request.setNewPassword(next);
        authService.changePassword(user.getId(), request);
    }

    private String resetLink(User user) {
        endThePause(user.getEmail());
        forgot(user.getEmail());
        return reload(user).getPasswordResetToken();
    }

    private void endThePause(String email) {
        @SuppressWarnings("unchecked") var paused = (ExpiringKeyStore<String, ?>) ReflectionTestUtils.getField(mailPause, "addresses");
        for (String kind : List.of(MailPauseLimiter.RESET, MailPauseLimiter.ALREADY_REGISTERED)) paused.remove(kind + ":" + email);
        sql.queryForList("select token from pending_registrations where email=?", String.class, email)
                .forEach(link -> paused.remove("link:" + link));
    }

    private MockHttpServletResponse forgot(String email) {
        return post("/api/auth/forgot-password", "{\"email\":\"%s\"}", email);
    }

    private MockHttpServletResponse login(String identifier, String password) {
        return post("/api/auth/login", "{\"identifier\":\"%s\",\"password\":\"%s\"}", identifier, password);
    }

    private List<String> answersToWrongPasswords(String identifier) {
        List<String> answers = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            MockHttpServletResponse answer = login(identifier, "a wrong guess");
            answers.add(answer.getStatus() + " " + message(answer));
        }
        return answers;
    }

    private MockHttpServletResponse signUp(String username, String email) {
        return register(username, email, PASSWORD, "ELDER", null);
    }

    private MockHttpServletResponse register(String username, String email, String password, String role, LocalDate born) {
        String date = born == null ? "" : ",\"dateOfBirth\":\"" + born + "\"";
        return post("/api/auth/register", "{\"username\":\"%s\",\"email\":\"%s\",\"password\":\"%s\",\"role\":\"%s\"%s}",
                username, email, password, role, date);
    }

    private MockHttpServletResponse verifyEmail(String token) {
        return post("/api/auth/verify-email", "{\"token\":\"%s\"}", token);
    }

    private String tokenOf(String username) {
        return sql.queryForObject("select token from pending_registrations where username=?", String.class, username);
    }

    private int waitingFor(String email) {
        return sql.queryForObject("select count(*) from pending_registrations where email=?", Integer.class, email);
    }

    private void endsAgo(String username, int days) {
        sql.update("update pending_registrations set expires_at=? where username=?",
                LocalDateTime.now().minusDays(days), username);
    }

    private String googleCode(String email) {
        return codes.store("{\"type\":\"NEEDS_ONBOARDING\",\"email\":\"" + email + "\",\"name\":\"Rose Lee\"}");
    }

    private MockHttpServletResponse complete(String code, String role, String username, String phone, String password) {
        String chosen = password == null ? "" : ",\"password\":\"" + password + "\"";
        return post("/api/auth/oauth/complete",
                "{\"onboardingToken\":\"%s\",\"role\":\"%s\",\"username\":\"%s\",\"phone\":\"%s\"%s}",
                code, role, username, phone, chosen);
    }

    private void assertRefusedOnTheServer(MockHttpServletResponse answer) {
        assertThat(answer.getStatus()).isEqualTo(409);
        assertThat(message(answer)).isEqualTo(SET_ON_THE_SERVER);
    }

    private MockHttpServletResponse post(String path, String body, Object... values) {
        return send(path, null, body, values);
    }

    private MockHttpServletResponse authed(String path, User user, String body, Object... values) {
        return send(path, user, body, values);
    }

    private MockHttpServletResponse send(String path, User user, String body, Object... values) {
        String ip = address();
        var request = MockMvcRequestBuilders.post(path).with(r -> { r.setRemoteAddr(ip); return r; })
                .contentType(MediaType.APPLICATION_JSON).content(body.formatted(values));
        if (user != null) {
            request.header("Authorization", "Bearer " + jwt.generateToken(user.getId().toString(), user.getEmail(),
                    user.getRole().name(), user.getTokenVersion()));
        }
        try {
            return mvc.perform(request).andReturn().getResponse();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String text(MockHttpServletResponse answer) {
        return new String(answer.getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String message(MockHttpServletResponse answer) {
        return text(answer).contains("\"message\"") ? JsonPath.read(text(answer), "$.message") : "";
    }

    private static void together(Runnable... work) {
        CyclicBarrier start = new CyclicBarrier(work.length);
        List<Thread> threads = new ArrayList<>();
        for (Runnable one : work) {
            threads.add(new Thread(() -> {
                try {
                    start.await();
                    one.run();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }));
        }
        threads.forEach(Thread::start);
        for (Thread thread : threads) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
