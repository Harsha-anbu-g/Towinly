package com.towinly.auth.oauth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.auth.security.JwtUtil;
import com.towinly.auth.service.GoogleLink;
import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.EmailService;
import com.towinly.common.service.OutsideCalls;
import com.towinly.notification.repository.PushTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@org.mockito.junit.jupiter.MockitoSettings(strictness = org.mockito.quality.Strictness.LENIENT)
class OAuth2SuccessHandlerTest {

    @Mock UserRepository userRepository;
    @Mock PushTokenRepository pushTokenRepository;
    @Mock EmailService emailService;
    @Mock HttpCookieOAuth2AuthorizationRequestRepository cookieRepo;
    @Mock OAuth2User oauthUser;
    @Mock Authentication authentication;

    private final OneTimeCodeStore codeStore = new OneTimeCodeStore();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private JwtUtil jwtUtil;
    private OAuth2SuccessHandler handler;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", "test-only-secret-never-used-in-production-safe-to-be-public");
        ReflectionTestUtils.setField(jwtUtil, "expirationMs", 3600000L);
        ReflectionTestUtils.invokeMethod(jwtUtil, "init");
        GoogleLink googleLink = new GoogleLink(userRepository, pushTokenRepository, emailService,
                new OutsideCalls(Runnable::run));
        handler = new OAuth2SuccessHandler(googleLink, jwtUtil, codeStore, cookieRepo, objectMapper);
        ReflectionTestUtils.setField(handler, "frontendRedirect", "http://localhost:5174");
    }

    @Test
    void returningGoogleUserKeepsTokenVersionAfterPasswordChange() throws Exception {
        User user = User.builder()
                .email("elder@email.com")
                .username("elder1")
                .fullName("Elder One")
                .role(UserRole.ELDER)
                .authProvider("GOOGLE")
                .setupCompleted(true)
                .tokenVersion(2)
                .build();
        user.setId(UUID.randomUUID());

        when(oauthUser.getAttribute("email")).thenReturn("elder@email.com");
        when(oauthUser.getAttribute("email_verified")).thenReturn(true);
        when(authentication.getPrincipal()).thenReturn(oauthUser);
        when(userRepository.findByEmail("elder@email.com")).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(request, response, authentication);

        String jwt = readyTokenFrom(response.getRedirectedUrl());
        int claimedVersion = jwtUtil.extractTokenVersion(jwt);
        assertThat(claimedVersion).isEqualTo(2);
        // Same check JwtAuthFilter applies on every request — a mismatch means a permanent 401.
        assertThat(claimedVersion).isEqualTo(user.getTokenVersion());
    }

    @Test
    void aMemberWhoJoinedByEmailGoesStraightInAndKeepsTheirChoices() throws Exception {
        User user = User.builder().email("elder@email.com").username("elder1").role(UserRole.BOTH)
                .phone("+14165550123").passwordHash("old").tokenVersion(1).build();
        user.setId(UUID.randomUUID());
        when(oauthUser.getAttribute("email")).thenReturn("Elder@Email.com");
        when(oauthUser.getAttribute("name")).thenReturn("Elder One");
        when(oauthUser.getAttribute("email_verified")).thenReturn(true);
        when(authentication.getPrincipal()).thenReturn(oauthUser);
        when(userRepository.findAllByEmailIgnoreCase("Elder@Email.com")).thenReturn(java.util.List.of(user));
        when(userRepository.save(user)).thenReturn(user);

        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication);

        assertThat(jwtUtil.extractTokenVersion(readyTokenFrom(response.getRedirectedUrl()))).isEqualTo(2);
        assertThat(user.getUsername()).isEqualTo("elder1");
        assertThat(user.getRole()).isEqualTo(UserRole.BOTH);
        assertThat(user.getPhone()).isEqualTo("+14165550123");
        assertThat(user.getFullName()).isEqualTo("Elder One");
        assertThat(user.isSetupCompleted()).isTrue();
        assertThat(user.getPasswordHash()).isNull();
        assertThat(user.getCredentialChangedAt()).isNotNull();
        org.mockito.Mockito.verify(pushTokenRepository).deleteByUserId(user.getId());
        org.mockito.Mockito.verify(emailService).sendGoogleLinkedEmail("elder@email.com", false);
    }

    @Test
    void aSuspendedMemberIsSentBackWithTheReason() throws Exception {
        User user = User.builder().email("elder@email.com").username("elder1").role(UserRole.ELDER)
                .passwordHash("old").isActive(false).build();
        user.setId(UUID.randomUUID());
        when(oauthUser.getAttribute("email")).thenReturn("elder@email.com");
        when(oauthUser.getAttribute("email_verified")).thenReturn(true);
        when(authentication.getPrincipal()).thenReturn(oauthUser);
        when(userRepository.findByEmail("elder@email.com")).thenReturn(Optional.of(user));

        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication);

        assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:5174/auth/callback?error=account_suspended");
        assertThat(user.getPasswordHash()).isEqualTo("old");
    }

    @Test
    void aNewPersonStillGetsTheSetupForm() throws Exception {
        when(oauthUser.getAttribute("email")).thenReturn("new@email.com");
        when(oauthUser.getAttribute("email_verified")).thenReturn(true);
        when(authentication.getPrincipal()).thenReturn(oauthUser);

        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication);

        String code = UriComponentsBuilder.fromUriString(response.getRedirectedUrl()).build().getQueryParams().getFirst("code");
        assertThat(codeStore.consume(code).orElseThrow()).contains("NEEDS_ONBOARDING", "new@email.com");
    }

    @Test
    void anAddressGoogleHasNotCheckedOpensNothing() throws Exception {
        when(oauthUser.getAttribute("email")).thenReturn("elder@email.com");
        when(oauthUser.getAttribute("email_verified")).thenReturn(false);
        when(authentication.getPrincipal()).thenReturn(oauthUser);

        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication);

        assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:5174/auth/callback?error=email_not_verified");
        org.mockito.Mockito.verifyNoInteractions(userRepository);
    }

    private String readyTokenFrom(String redirectedUrl) throws Exception {
        String code = UriComponentsBuilder.fromUriString(redirectedUrl)
                .build().getQueryParams().getFirst("code");
        String json = codeStore.consume(code).orElseThrow();
        Map<String, String> payload = objectMapper.readValue(json, new TypeReference<>() {});
        assertThat(payload.get("type")).isEqualTo("READY");
        return payload.get("token");
    }
}
