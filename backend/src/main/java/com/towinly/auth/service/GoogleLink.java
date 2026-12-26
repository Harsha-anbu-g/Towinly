package com.towinly.auth.service;

import com.towinly.common.entity.User;
import com.towinly.common.persistence.AdvisoryLocking;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.EmailService;
import com.towinly.common.service.OutsideCalls;
import com.towinly.common.service.UserIdentifierResolver;
import com.towinly.notification.repository.PushTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

/** Joins an account that already exists to the Google sign-in with the same address. */
@Service
@RequiredArgsConstructor
public class GoogleLink {

    private final UserRepository userRepository;
    private final PushTokenRepository pushTokenRepository;
    private final EmailService emailService;
    private final OutsideCalls outsideCalls;

    /**
     * Links the account with this address when it needs no set-up form, and keeps its role, username and phone.
     * @return the account, or empty when the person still has to fill in the form
     */
    @Transactional
    public Optional<User> linkFinishedAccount(String email, String googleName) {
        if (email == null || email.isBlank()) return Optional.empty();
        userRepository.lockUntilCommit(lockFor(email));
        Optional<User> found = UserIdentifierResolver.byEmail(userRepository, email);
        found.ifPresent(AuthService::refuseSuspended);
        return found.filter(GoogleLink::hasFinishedSignUp).map(user -> {
            link(user, googleName, false);
            return userRepository.save(user);
        });
    }

    /** Only an account Google made without its form has neither. An email sign-up always brings a password. */
    static boolean hasFinishedSignUp(User user) {
        return user.isSetupCompleted() || user.getPasswordHash() != null;
    }

    void link(User user, String googleName, boolean choseNewPassword) {
        user.setAuthProvider("GOOGLE");
        // Whoever signed this address up chose that password, and it may not have been
        // the person Google has just confirmed. It goes, and so does every open session.
        if (!user.isSetupCompleted() && user.getPasswordHash() != null) {
            user.setPasswordHash(null);
            user.setTokenVersion(user.getTokenVersion() + 1);
            user.setCredentialChangedAt(LocalDateTime.now());
            pushTokenRepository.deleteByUserId(user.getId());
            String email = user.getEmail();
            outsideCalls.afterSave("google linked mail", () -> emailService.sendGoogleLinkedEmail(email, choseNewPassword));
        }
        if ((user.getFullName() == null || user.getFullName().isBlank()) && googleName != null && !googleName.isBlank()) {
            user.setFullName(googleName);
        }
        user.setSetupCompleted(true);
        user.setEmailVerified(true); // Google has already verified this address
    }

    /** Everything that makes or links the account of one address takes this lock before it reads. */
    static long lockFor(String email) {
        return AdvisoryLocking.key("sign-up:" + email.trim().toLowerCase(Locale.ROOT));
    }
}
