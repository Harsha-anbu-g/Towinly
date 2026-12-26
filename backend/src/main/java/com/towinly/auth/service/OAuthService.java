package com.towinly.auth.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.auth.dto.AuthResponse;
import com.towinly.auth.dto.OAuthCompleteRequest;
import com.towinly.auth.dto.OAuthExchangeResponse;
import com.towinly.auth.oauth.OneTimeCodeStore;
import com.towinly.auth.security.JwtUtil;
import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.PendingRegistrationRepository;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.PhoneNumbers;
import com.towinly.common.service.UserIdentifierResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class OAuthService {

    private final OneTimeCodeStore codeStore;
    private final UserRepository userRepository;
    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper;
    private final PasswordEncoder passwordEncoder;
    private final GoogleLink googleLink;
    private final PendingRegistrationRepository pendingRepository;
    private final com.towinly.auth.security.PasswordPolicy passwordPolicy;

    @Transactional
    public OAuthExchangeResponse exchange(String code) {
        String json = codeStore.consume(code)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or expired code. Please try signing in again."));

        Map<String, String> parsed = parse(json);
        String type = parsed.get("type");

        if ("READY".equals(type)) {
            return OAuthExchangeResponse.ready(parsed.get("token"));
        }

        if ("NEEDS_ONBOARDING".equals(type)) {
            String email = parsed.get("email");
            String name = parsed.get("name");
            Map<String, String> onbPayload = Map.of(
                    "email", email != null ? email : "",
                    "name", name != null ? name : ""
            );
            String onbToken = codeStore.store(toJson(onbPayload));
            return OAuthExchangeResponse.needsOnboarding(onbToken, email, name);
        }

        throw new IllegalStateException("Unknown code type: " + type);
    }

    @Transactional
    public AuthResponse complete(OAuthCompleteRequest request) {
        if (request.getRole() != UserRole.ELDER && request.getRole() != UserRole.HELPER
                && request.getRole() != UserRole.FAMILY) {
            throw new IllegalArgumentException("Role must be ELDER, HELPER or FAMILY");
        }

        String json = codeStore.peek(request.getOnboardingToken()).orElseThrow(OAuthService::sessionExpired);

        Map<String, String> parsed = parse(json);
        String email = parsed.get("email");
        String googleName = parsed.get("name");
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Invalid onboarding session.");
        }

        userRepository.lockUntilCommit(GoogleLink.lockFor(email));
        Optional<User> found = UserIdentifierResolver.byEmail(userRepository, email);
        found.ifPresent(AuthService::refuseSuspended);
        // An account that is already set up keeps its username and role, whatever the form says.
        boolean alreadySetUp = found.filter(GoogleLink::hasFinishedSignUp).isPresent();
        String username = alreadySetUp ? found.get().getUsername() : request.getUsername();
        boolean choseNewPassword = request.getPassword() != null && !request.getPassword().isBlank();

        // Checked before the one-time code is used up, so a refused answer can simply be corrected and sent again.
        if (choseNewPassword) {
            passwordPolicy.validate(request.getPassword(), username, email);
        }
        boolean newName = found.map(user -> !username.equals(user.getUsername())).orElse(true);
        if (newName && userRepository.existsByUsername(username)) {
            throw new IllegalArgumentException("Username already taken. Please choose another.");
        }
        String phone = found.map(User::getPhone).filter(saved -> !saved.isBlank())
                .orElseGet(() -> checkedPhone(request, found.orElse(null)));
        useUp(request.getOnboardingToken());
        pendingRepository.deleteByEmail(email.trim().toLowerCase(Locale.ROOT));

        if (found.isPresent()) {
            User existing = found.get();
            existing.setUsername(username);
            existing.setPhone(phone);
            if (!alreadySetUp) {
                existing.setRole(request.getRole());
            }
            googleLink.link(existing, googleName, choseNewPassword);
            if (existing.getPasswordHash() == null && choseNewPassword) {
                existing.setPasswordHash(passwordEncoder.encode(request.getPassword()));
                existing.setCredentialChangedAt(LocalDateTime.now());
            }
            return newSession(userRepository.save(existing));
        }

        User user = User.builder()
                .username(username)
                .email(email)
                .fullName(googleName)
                .phone(phone)
                .passwordHash(choseNewPassword ? passwordEncoder.encode(request.getPassword()) : null)
                .role(request.getRole())
                .authProvider("GOOGLE")
                .setupCompleted(true)
                .emailVerified(true) // Google has already verified this address
                .build();
        return newSession(userRepository.save(user));
    }

    private AuthResponse newSession(User user) {
        String jwt = jwtUtil.generateToken(user.getId().toString(), user.getEmail(),
                user.getRole().name(), user.getTokenVersion());
        return new AuthResponse(jwt, user.getRole().name(), user.getId().toString());
    }

    private String checkedPhone(OAuthCompleteRequest request, User member) {
        Optional<String> phone = PhoneNumbers.toSave(request.getPhone(), member);
        boolean taken = phone.isPresent() && userRepository.someoneElseHasPhone(
                PhoneNumbers.storedForms(phone.get()), member == null ? null : member.getId());
        if (phone.isPresent() && !taken) return phone.get();
        // Counted before it is answered, so one code cannot be used to test a list of numbers.
        if (!codeStore.countRefusal(request.getOnboardingToken())) throw sessionExpired();
        throw new IllegalArgumentException(taken
                ? "This phone number is already registered." : "Please check the phone number.");
    }

    private void useUp(String onboardingToken) {
        codeStore.consume(onboardingToken).orElseThrow(OAuthService::sessionExpired);
    }

    private static IllegalArgumentException sessionExpired() {
        return new IllegalArgumentException("Session expired. Please sign in with Google again.");
    }

    private Map<String, String> parse(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to parse OAuth code payload", e);
        }
    }

    private String toJson(Map<String, String> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize OAuth payload", e);
        }
    }
}
