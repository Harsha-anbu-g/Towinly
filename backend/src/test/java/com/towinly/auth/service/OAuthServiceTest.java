package com.towinly.auth.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.auth.dto.AuthResponse;
import com.towinly.auth.dto.OAuthCompleteRequest;
import com.towinly.auth.oauth.OneTimeCodeStore;
import com.towinly.auth.security.JwtUtil;
import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OAuthServiceTest {

    @Mock UserRepository userRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock com.towinly.common.service.EmailService emailService;
    @Mock com.towinly.notification.repository.PushTokenRepository pushTokenRepository;
    @Mock com.towinly.common.repository.PendingRegistrationRepository pendingRepository;

    private final OneTimeCodeStore codeStore = new OneTimeCodeStore();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private JwtUtil jwtUtil;
    private OAuthService oauthService;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", "test-only-secret-never-used-in-production-safe-to-be-public");
        ReflectionTestUtils.setField(jwtUtil, "expirationMs", 3600000L);
        ReflectionTestUtils.invokeMethod(jwtUtil, "init");
        GoogleLink googleLink = new GoogleLink(userRepository, pushTokenRepository, emailService,
                new com.towinly.common.service.OutsideCalls(Runnable::run));
        oauthService = new OAuthService(codeStore, userRepository, jwtUtil, objectMapper, passwordEncoder,
                googleLink, pendingRepository, new com.towinly.auth.security.PasswordPolicy());
        org.mockito.Mockito.lenient().when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void googleSignInKeepsTokenVersionOfUserWhoChangedPassword() throws Exception {
        // A user who has reset or changed their password has tokenVersion >= 1.
        User existing = User.builder()
                .email("elder@email.com")
                .username("elder1")
                .role(UserRole.ELDER)
                .tokenVersion(3)
                .build();
        existing.setId(UUID.randomUUID());

        when(userRepository.findByEmail("elder@email.com")).thenReturn(Optional.of(existing));

        AuthResponse response = oauthService.complete(completeRequest("elder@email.com", "Elder One", "elder1"));

        int claimedVersion = jwtUtil.extractTokenVersion(response.getToken());
        assertThat(claimedVersion).isEqualTo(3);
        // Same check JwtAuthFilter applies on every request — a mismatch means a permanent 401.
        assertThat(claimedVersion).isEqualTo(existing.getTokenVersion());
    }

    @Test
    void googleSignUpMintsTokenVersionZeroForBrandNewUser() throws Exception {
        when(userRepository.existsByUsername("newbie")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User toSave = invocation.getArgument(0);
            toSave.setId(UUID.randomUUID());
            return toSave;
        });

        AuthResponse response = oauthService.complete(completeRequest("new@email.com", "New Bie", "newbie"));

        assertThat(jwtUtil.extractTokenVersion(response.getToken())).isZero();
    }

    @Test
    void aTakenUsernameCanBeCorrectedAndSentAgain() throws Exception {
        when(userRepository.existsByUsername("taken")).thenReturn(true);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User toSave = invocation.getArgument(0);
            toSave.setId(UUID.randomUUID());
            return toSave;
        });
        OAuthCompleteRequest request = completeRequest("new@email.com", "New Bie", "taken");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> oauthService.complete(request))
                .hasMessageStartingWith("Username already taken");
        ReflectionTestUtils.setField(request, "username", "free_name");
        assertThat(oauthService.complete(request).getToken()).isNotBlank();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> oauthService.complete(request))
                .hasMessageStartingWith("Session expired");
    }

    @Test
    void theFirstGoogleSetupDropsAPasswordSomebodyElseMayHaveChosen() throws Exception {
        User existing = User.builder().email("elder@email.com").username("elder1").role(UserRole.ELDER)
                .passwordHash("chosen-by-a-stranger").tokenVersion(2).build();
        existing.setId(UUID.randomUUID());
        when(userRepository.findByEmail("elder@email.com")).thenReturn(Optional.of(existing));

        AuthResponse response = oauthService.complete(completeRequest("elder@email.com", "Elder One", "elder1"));

        assertThat(existing.getPasswordHash()).isNull();
        assertThat(existing.getCredentialChangedAt()).isNotNull();
        assertThat(existing.getTokenVersion()).isEqualTo(3);
        assertThat(jwtUtil.extractTokenVersion(response.getToken())).isEqualTo(3);
    }

    private OAuthCompleteRequest completeRequest(String email, String name, String username) throws Exception {
        String onboardingToken = codeStore.store(
                objectMapper.writeValueAsString(Map.of("email", email, "name", name)));

        OAuthCompleteRequest request = new OAuthCompleteRequest();
        ReflectionTestUtils.setField(request, "onboardingToken", onboardingToken);
        ReflectionTestUtils.setField(request, "role", UserRole.ELDER);
        ReflectionTestUtils.setField(request, "phone", "+14165550123");
        ReflectionTestUtils.setField(request, "username", username);
        return request;
    }

    @Test
    void theEmailAfterGoogleSetupWaitsForTheSaveAndLeavesTheRequest() {
        java.util.List<Runnable> waiting = new java.util.ArrayList<>();
        GoogleLink link = new GoogleLink(userRepository, pushTokenRepository, emailService,
                new com.towinly.common.service.OutsideCalls(waiting::add));
        User existing = User.builder().email("elder@email.com").username("elder1").role(UserRole.ELDER)
                .passwordHash("old").build();
        existing.setId(UUID.randomUUID());
        when(userRepository.findByEmail("elder@email.com")).thenReturn(Optional.of(existing));

        link.linkFinishedAccount("elder@email.com", "Elder One");

        org.mockito.Mockito.verifyNoInteractions(emailService);
        assertThat(waiting).hasSize(1);
        waiting.get(0).run();
        org.mockito.Mockito.verify(emailService).sendGoogleLinkedEmail("elder@email.com", false);
    }

    @Test
    void theEmailAfterGoogleSetupSaysWhatHappenedToThePassword() throws Exception {
        for (String chosen : new String[]{null, "new-password-1"}) {
            User existing = User.builder().email("elder@email.com").username("elder1").role(UserRole.ELDER)
                    .passwordHash("old").build();
            existing.setId(UUID.randomUUID());
            when(userRepository.findByEmail("elder@email.com")).thenReturn(Optional.of(existing));
            OAuthCompleteRequest request = completeRequest("elder@email.com", "Elder One", "elder1");
            ReflectionTestUtils.setField(request, "password", chosen);

            oauthService.complete(request);

            org.mockito.Mockito.verify(emailService).sendGoogleLinkedEmail("elder@email.com", chosen != null);
        }
    }

    @Test
    void theFifthRefusedNumberEndsTheSetup() throws Exception {
        when(userRepository.someoneElseHasPhone(any(), any())).thenReturn(true);
        OAuthCompleteRequest request = completeRequest("new@email.com", "New", "newmember");

        for (int i = 0; i < 5; i++) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> oauthService.complete(request))
                    .hasMessage("This phone number is already registered.");
        }

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> oauthService.complete(request))
                .hasMessageStartingWith("Session expired");
    }

    @Test
    void aGoogleAccountThatNeverChoseANameStillChoosesOne() throws Exception {
        User madeByGoogle = User.builder().email("old@email.com").username("old_1a2b").role(UserRole.ELDER)
                .authProvider("GOOGLE").build();
        madeByGoogle.setId(UUID.randomUUID());
        when(userRepository.findByEmail("old@email.com")).thenReturn(Optional.of(madeByGoogle));
        OAuthCompleteRequest request = completeRequest("old@email.com", "Old Friend", "oldfriend");
        ReflectionTestUtils.setField(request, "role", UserRole.HELPER);

        oauthService.complete(request);

        assertThat(madeByGoogle.getUsername()).isEqualTo("oldfriend");
        assertThat(madeByGoogle.getRole()).isEqualTo(UserRole.HELPER);
        assertThat(madeByGoogle.getPhone()).isEqualTo("+14165550123");
        assertThat(madeByGoogle.isSetupCompleted()).isTrue();
        org.mockito.Mockito.verifyNoInteractions(emailService, pushTokenRepository);
    }

    @Test
    void aFamilyMemberCanJoinWithGoogle() throws Exception {
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
        OAuthCompleteRequest request = completeRequest("daughter@email.com", "Sarah", "sarah1");
        ReflectionTestUtils.setField(request, "role", UserRole.FAMILY);

        assertThat(oauthService.complete(request).getRole()).isEqualTo("FAMILY");

        ReflectionTestUtils.setField(request, "role", UserRole.ADMIN);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> oauthService.complete(request))
                .hasMessageStartingWith("Role must be");
    }

    @Test
    void aNumberFromAnUnclearCountryIsAskedForAgainAndTheSignUpStaysOpen() throws Exception {
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
        OAuthCompleteRequest request = completeRequest("new@email.com", "New", "newmember");
        ReflectionTestUtils.setField(request, "phone", "647 555 0123");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> oauthService.complete(request))
                .hasMessage("Please check the phone number.");

        ReflectionTestUtils.setField(request, "phone", "+1 647 555 0123");
        assertThat(oauthService.complete(request).getToken()).isNotBlank();
    }

    @Test
    void aWeakPasswordIsRefusedAndTheSignUpStaysOpen() throws Exception {
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
        OAuthCompleteRequest request = completeRequest("new@email.com", "New", "newmember");
        ReflectionTestUtils.setField(request, "password", "password123");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> oauthService.complete(request))
                .hasMessageStartingWith("Please choose a stronger password");

        ReflectionTestUtils.setField(request, "password", "slow tortoise walks 41");
        assertThat(oauthService.complete(request).getToken()).isNotBlank();
    }
}
