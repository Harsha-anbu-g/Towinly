package com.towinly.auth.service;

import com.towinly.auth.dto.*;
import com.towinly.auth.security.JwtUtil;
import com.towinly.auth.security.LoginRateLimiter;
import com.towinly.auth.security.MailPauseLimiter;
import com.towinly.auth.security.OtpRateLimiter;
import com.towinly.auth.security.PasswordPolicy;
import com.towinly.common.entity.PendingRegistration;
import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.common.exception.ForbiddenException;
import com.towinly.common.repository.PendingRegistrationRepository;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.seed.DemoDataSeeder;
import com.towinly.common.service.EmailService;
import com.towinly.common.service.OutsideCalls;
import com.towinly.common.service.PostHogService;
import com.towinly.common.service.S3Service;
import com.towinly.common.service.TrustScoreService;
import com.towinly.common.service.UserIdentifierResolver;
import com.towinly.emergency.service.SosService;
import com.towinly.notification.repository.PushTokenRepository;
import com.towinly.notification.service.ExpoPushService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int  MAX_OTP_ATTEMPTS = 5;
    private static final long LOCKOUT_MINUTES  = 15;
    /** How long a used confirmation link is still recognised. */
    private static final long USED_LINK_DAYS   = 30;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    /** A real bcrypt hash of a random string, compared against when no account matches. */
    private static final String TIMING_DUMMY_HASH =
            new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                    .encode(UUID.randomUUID().toString());

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final S3Service s3Service;
    private final SosService sosService;
    private final TrustScoreService trustScoreService;
    private final LoginRateLimiter loginRateLimiter;
    private final OtpRateLimiter otpRateLimiter;
    private final EmailService emailService;
    private final PostHogService postHogService;
    private final PendingRegistrationRepository pendingRepository;
    private final PasswordPolicy passwordPolicy;
    private final MailPauseLimiter mailPauseLimiter;
    private final OutsideCalls outsideCalls;
    private final ExpoPushService expoPushService;
    private final PushTokenRepository pushTokenRepository;

    @Value("${app.mail.verify-base-url}")
    private String verifyBaseUrl;

    @Value("${app.admin.email:}")
    private String adminEmail;

    @Value("${app.admin.password:}")
    private String adminPassword;

    /**
     * Manual signup. We do NOT create a real account here — we hold the signup in
     * pending_registrations and only create the User when the email link is clicked.
     *
     * <p>It never says whether the ADDRESS already belongs to somebody (SEC-08).
     * Towinly's members are elderly, and being one implies living alone and letting
     * strangers in, so "is this person registered?" is a targeting question, and an
     * email list plus this endpoint used to answer it in bulk. Login and
     * forgot-password have always answered everybody the same way; this now matches
     * them. A duplicate is settled through the inbox instead: the address that already
     * exists is written to, and the caller — who may be anybody — is told nothing.
     * A taken USERNAME, by contrast, is named plainly: handles are public in-app, and
     * the shipped clients can only explain the clash at signup time (see below).
     */
    @Transactional
    public void register(RegisterRequest request) {
        if (request.getRole() != UserRole.ELDER
                && request.getRole() != UserRole.HELPER
                && request.getRole() != UserRole.BOTH
                && request.getRole() != UserRole.FAMILY) {
            throw new IllegalArgumentException("Role must be ELDER, HELPER, BOTH, or FAMILY");
        }
        // A username is public in this product (profiles and connection cards fall
        // back to it), so naming a clash tells an attacker nothing they could not
        // read off a profile — and it MUST be named here, before the email goes out.
        // Deferring it to verify-email walked a real person into a loop the shipped
        // apps cannot explain: signup reads as accepted, the link then fails with a
        // generic "link didn't work — sign up again", and the same username fails
        // the same way forever. It sits BEFORE the email check below so the answer
        // never varies with whether the address is registered (no email oracle).
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new IllegalArgumentException("Username already taken");
        }
        String email = plainEmail(request.getEmail());
        // The password is judged BEFORE the address is looked at, on purpose: if the
        // duplicate-email return came first, a deliberately weak password would draw
        // no complaint for a member and "too weak" for a stranger, which is the same
        // oracle by another door.
        passwordPolicy.validate(request.getPassword(), request.getUsername(), email);

        // Hashed on every path, including the duplicate one below. Bcrypt is by far the
        // slowest thing register does, so skipping it for a known address would let a
        // stopwatch answer the question the response refuses to.
        String passwordHash = passwordEncoder.encode(request.getPassword());

        // Anti-enumeration (SEC-08): an address that already belongs to an account
        // gets the very same answer a fresh one does. Saying "Email already
        // registered" confirmed which people on a list were members. Nothing is
        // written, so no second account exists. login and forgotPassword already
        // work this way; this path was the outlier.
        if (userRepository.existsByEmailIgnoreCase(email)) {
            // The caller is told nothing, but the address's real owner is: a person
            // who simply forgot they had an account would otherwise wait forever for
            // a verification mail that is never coming, with no way to find out why.
            // The note goes only to the address that already exists, so it tells a
            // stranger nothing, and it carries the way back in.
            if (mailPauseLimiter.mayMail(MailPauseLimiter.ALREADY_REGISTERED, email)) {
                outsideCalls.afterSave("already registered mail",
                        () -> emailService.sendAlreadyRegisteredEmail(email, verifyBaseUrl + "/login"));
            }
            return;
        }

        // Earlier sign-ups with this address stay: somebody else may have made this one, and
        // each link creates only the account its own form asked for.
        PendingRegistration pending = PendingRegistration.builder()
                .username(request.getUsername())
                .email(email)
                .passwordHash(passwordHash)
                .role(request.getRole().name())
                .dateOfBirth(request.getDateOfBirth())
                .token(newVerificationToken())
                .expiresAt(LocalDateTime.now().plusHours(24))
                .build();
        pendingRepository.save(pending);

        mailVerificationLink(pending);
        postHogService.capture("pending:" + UUID.randomUUID(), "user_signup_started",
                Map.of("role", request.getRole().name()));
    }

    public AuthResponse login(LoginRequest request) {
        String id = request.getIdentifier().trim();
        User user = resolveUser(id);
        // Wrong tries count under the text typed, for everybody alike, so a locked answer
        // never tells a stranger whether the account exists. They also count per ACCOUNT:
        // "+15145550101", "+1 514 555 0101" and the username are one person, and a guesser
        // must not get five more tries with every spelling.
        String typed = "i:" + id.toLowerCase(Locale.ROOT);
        String account = user != null ? "u:" + user.getId() : null;

        // Checked BEFORE the password. Honouring a correct password during a lock
        // made the lock meaningless: a guesser was only ever slowed on wrong guesses,
        // and the right one still walked in. The owner's way past a lock is the
        // password reset, which clears it (see resetPassword).
        loginRateLimiter.checkLocked(typed);
        // Refused like a wrong password. Its own sentence would say that another spelling
        // led to the same account.
        boolean accountLocked = account != null && loginRateLimiter.isLocked(account);

        // A miss still pays for one bcrypt, so the response time does not say
        // whether the identifier belongs to somebody.
        String hash = user != null && user.getPasswordHash() != null
                ? user.getPasswordHash() : TIMING_DUMMY_HASH;
        boolean credentialsOk = passwordEncoder.matches(request.getPassword(), hash)
                && user != null && user.getPasswordHash() != null;

        if (credentialsOk && !accountLocked) {
            loginRateLimiter.reset(typed);
            loginRateLimiter.reset(account);
            refuseSuspended(user);
            return newSession(user);
        }

        loginRateLimiter.checkNotLocked(typed);
        loginRateLimiter.recordFailure(typed, account);
        if (account != null && !accountLocked) {
            loginRateLimiter.recordFailure(account);
        }
        throw new IllegalArgumentException("Invalid credentials");
    }

    private AuthResponse newSession(User user) {
        String token = jwtUtil.generateToken(user.getId().toString(), user.getEmail(),
                user.getRole().name(), user.getTokenVersion());
        return new AuthResponse(token, user.getRole().name(), user.getId().toString());
    }

    /** Only for somebody who has just proven who they are: nobody else may learn it. */
    static void refuseSuspended(User user) {
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ForbiddenException("This account is suspended. Please write to help@towinly.com.");
        }
    }

    /**
     * Clicking the email link is what actually creates the account. Opening it again later is
     * answered as a success too, and never logs anybody in.
     */
    // A dead link throws, and the removal of its row has to survive that.
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void verifyEmail(String token) {
        pendingRepository.findEmailByToken(token)
                .ifPresent(email -> userRepository.lockUntilCommit(GoogleLink.lockFor(email)));
        PendingRegistration pending = pendingRepository.findByToken(token).orElse(null);
        if (pending == null) {
            if (alreadyConfirmedWith(token)) return;
            throw new IllegalArgumentException("Invalid or expired verification link.");
        }
        if (pending.getExpiresAt() == null || pending.getExpiresAt().isBefore(LocalDateTime.now())) {
            pendingRepository.delete(pending);
            throw new IllegalArgumentException("This verification link has expired. Please sign up again.");
        }
        // Re-check uniqueness at creation time — someone may have taken it since signup.
        if (userRepository.existsByEmailIgnoreCase(pending.getEmail())) {
            pendingRepository.delete(pending);
            throw new IllegalArgumentException("Email already registered");
        }
        // Signup stopped answering this (see register), so a clash lands here instead.
        // Saying it plainly is safe now: this link reached one mailbox, and whoever opened
        // it is holding that mailbox. The staged row goes too — it can never become an
        // account, and leaving it would only let "resend" walk them into the same wall.
        if (userRepository.existsByUsername(pending.getUsername())) {
            pendingRepository.delete(pending);
            throw new IllegalArgumentException(
                    "Username already taken. Please sign up again and pick a different one.");
        }

        User user = User.builder()
                .username(pending.getUsername())
                .email(pending.getEmail())
                .passwordHash(pending.getPasswordHash())
                .role(UserRole.valueOf(pending.getRole()))
                .dateOfBirth(pending.getDateOfBirth())
                .emailVerified(true)
                .emailVerificationToken(token)
                .emailVerificationExpiresAt(LocalDateTime.now().plusDays(USED_LINK_DAYS))
                .build();
        User saved = userRepository.save(user);
        pendingRepository.deleteByEmail(pending.getEmail());
        postHogService.capture(saved.getId().toString(), "user_signed_up",
                Map.of("role", saved.getRole().name()));
    }

    private boolean alreadyConfirmedWith(String token) {
        return userRepository.findByEmailVerificationToken(token)
                .map(User::getEmailVerificationExpiresAt)
                .filter(until -> until.isAfter(LocalDateTime.now()))
                .isPresent();
    }

    /**
     * Re-send the newest pending verification link. Anti-enumeration: no-op if no pending signup exists.
     * It is the same link again, so the one in an earlier mail keeps working.
     */
    @Transactional
    public void resendVerification(String email) {
        pendingRepository.findFirstByEmailIgnoreCaseOrderByCreatedAtDesc(plainEmail(email)).ifPresent(pending -> {
            pending.setExpiresAt(LocalDateTime.now().plusHours(24));
            pendingRepository.save(pending);
            mailVerificationLink(pending);
        });
    }

    private void mailVerificationLink(PendingRegistration pending) {
        String email = pending.getEmail();
        String username = pending.getUsername();
        UserRole role = UserRole.valueOf(pending.getRole());
        String link = verifyBaseUrl + "/verify-email?token=" + pending.getToken();
        if (mailPauseLimiter.mayMailLink(pending.getToken(), email)) {
            outsideCalls.afterSave("confirmation mail",
                    () -> emailService.sendVerificationEmail(email, username, role, link));
        }
    }

    private static String plainEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String newVerificationToken() {
        return UUID.randomUUID().toString().replace("-", "")
                + Long.toHexString(SECURE_RANDOM.nextLong());
    }

    /**
     * Email a password-reset link. Anti-enumeration: always returns normally. A link that is still
     * good is sent again and lives another hour, so nobody can kill it by asking for a new one.
     */
    @Transactional
    public void forgotPassword(String email) {
        UserIdentifierResolver.byEmail(userRepository, email).ifPresent(user -> {
            String address = user.getEmail();
            if (passwordIsSetOnTheServer(user) || !mailPauseLimiter.mayMail(MailPauseLimiter.RESET, address)) return;
            LocalDateTime now = LocalDateTime.now();
            boolean stillGood = user.getPasswordResetToken() != null
                    && user.getPasswordResetExpiresAt() != null
                    && user.getPasswordResetExpiresAt().isAfter(now);
            String token = stillGood ? user.getPasswordResetToken() : newVerificationToken();
            user.setPasswordResetToken(token);
            user.setPasswordResetExpiresAt(now.plusHours(1));
            userRepository.save(user);
            outsideCalls.afterSave("password reset mail",
                    () -> emailService.sendPasswordResetEmail(address, verifyBaseUrl + "/reset-password?token=" + token));
        });
    }

    /** AdminSeeder writes this one back at every start, so a change made here would not last. */
    private boolean passwordIsSetOnTheServer(User user) {
        return adminEmail != null && !adminEmail.isBlank() && adminPassword != null && !adminPassword.isBlank()
                && adminEmail.trim().equalsIgnoreCase(user.getEmail());
    }

    private void refuseServerPassword(User user) {
        if (passwordIsSetOnTheServer(user)) {
            throw new IllegalStateException("This password is set on the server. Please change it there.");
        }
    }

    /** Tells the owner by mail and on their phones, and ends any reset link that is still open. */
    private void passwordWasChanged(User user) {
        user.setPasswordResetToken(null);
        user.setPasswordResetExpiresAt(null);
        String email = user.getEmail();
        outsideCalls.afterSave("password changed mail",
                () -> emailService.sendPasswordChangedEmail(email, verifyBaseUrl + "/forgot-password"));
        expoPushService.sendToUser(user.getId(), "Towinly",
                "Your password was changed. If this was not you, write to help@towinly.com.",
                Map.of("type", "password_changed"));
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        User user = userRepository.findByPasswordResetToken(token)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or expired reset link."));
        if (user.getPasswordResetExpiresAt() == null
                || user.getPasswordResetExpiresAt().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("This reset link has expired. Request a new one.");
        }
        refuseServerPassword(user);
        passwordPolicy.validate(newPassword, user.getUsername(), user.getEmail());
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setTokenVersion(user.getTokenVersion() + 1); // invalidate any existing sessions
        // Dates the bump, which token_version alone cannot. A reset is the exact move an
        // attacker holding the elder's inbox makes, so this is what freezes her Sealed box
        // for seven days — see SealedBoxService#revealFrozenUntil.
        user.setCredentialChangedAt(LocalDateTime.now());
        passwordWasChanged(user);
        userRepository.save(user);
        // Every phone that was signed in is signed out now, so it stops showing names on its lock screen.
        pushTokenRepository.deleteByUserId(user.getId());
        // Proving the inbox is the way out of a login lockout.
        loginRateLimiter.resetAccount("u:" + user.getId());
        loginRateLimiter.reset("pw:" + user.getId());
    }

    /** Ends every log-in this person has, and returns a new one for the device they are using. */
    @Transactional
    public AuthResponse changePassword(UUID userId, ChangePasswordRequest request) {
        String guesses = "pw:" + userId;
        loginRateLimiter.checkLocked(guesses);
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        // Again, now that guesses sent at the same time have been counted.
        loginRateLimiter.checkLocked(guesses);
        refuseServerPassword(user);

        // Google-only accounts have no local password to verify against.
        if (user.getPasswordHash() == null) {
            throw new IllegalArgumentException("This account uses Google sign-in, so it has no password to change.");
        }
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPasswordHash())) {
            loginRateLimiter.checkNotLocked(guesses);
            loginRateLimiter.recordFailure(guesses);
            throw new IllegalArgumentException("Current password is incorrect.");
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPasswordHash())) {
            throw new IllegalArgumentException("New password must be different from your current password.");
        }
        passwordPolicy.validate(request.getNewPassword(), user.getUsername(), user.getEmail());

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        user.setTokenVersion(user.getTokenVersion() + 1);
        // The other half of the pair above. A change made from inside the account freezes the
        // Sealed box for the same seven days: from the server's side the two are the same
        // event, and treating the "safe" one as exempt would be the hole worth walking through.
        user.setCredentialChangedAt(LocalDateTime.now());
        passwordWasChanged(user);
        userRepository.save(user);
        // The device in use registers again when it takes the new log-in.
        pushTokenRepository.deleteByUserId(userId);
        loginRateLimiter.reset(guesses);
        return newSession(user);
    }

    /**
     * First-time password for a Google-only account, so it can also sign in with
     * username + password. Refuses if a password already exists — changing one
     * must go through changePassword, which verifies the current password.
     */
    @Transactional
    public void setPassword(UUID userId, String newPassword) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        refuseServerPassword(user);

        if (user.getPasswordHash() != null) {
            throw new IllegalArgumentException("This account already has a password. Use Change Password instead.");
        }
        passwordPolicy.validate(newPassword, user.getUsername(), user.getEmail());

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        // A first password freezes the Sealed box like a new one: an open session was enough to set it.
        user.setCredentialChangedAt(LocalDateTime.now());
        passwordWasChanged(user);
        userRepository.save(user);
    }

    private User resolveUser(String identifier) {
        // Logic extracted to UserIdentifierResolver so family requests reuse the
        // exact login lookup semantics (email / normalized phone / username).
        return com.towinly.common.service.UserIdentifierResolver
                .resolve(userRepository, identifier).orElse(null);
    }

    @Transactional
    public VerifyIdResponse verifyId(UUID userId, String url) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        String previous = user.getIdDocumentUrl();
        if (user.getVerificationStatus() == VerificationStatus.VERIFIED) {
            s3Service.deleteFile(userId, url);
            return VerifyIdResponse.builder()
                    .documentUrl(previous)
                    .verificationStatus(VerificationStatus.VERIFIED.name())
                    .build();
        }
        user.setIdDocumentUrl(url);
        if (previous != null) s3Service.deleteFile(userId, previous);
        user.setVerificationStatus(VerificationStatus.PENDING);
        userRepository.save(user);
        trustScoreService.recalculate(userId);

        return VerifyIdResponse.builder()
                .documentUrl(url)
                .verificationStatus(VerificationStatus.PENDING.name())
                .build();
    }

    @Transactional
    public void requestPhoneOtp(UUID userId) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        if (user.getPhone() == null || user.getPhone().isBlank()) {
            throw new IllegalArgumentException("Please add your phone number first.");
        }
        if (user.getEmail() != null && DemoDataSeeder.DEMO_EMAILS.contains(user.getEmail())) {
            throw new IllegalStateException("The demo accounts can't get text messages.");
        }
        if (user.isPhoneVerified()) {
            throw new IllegalStateException("This phone number is already confirmed.");
        }
        refuseWhileCodesAreLocked(user);
        // Each send fires a paid SMS — rate-limit per user and per number to prevent spam/abuse.
        String number = user.getPhone();
        otpRateLimiter.check(userId);
        otpRateLimiter.checkDay(userId, number);

        String otp = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        user.setPhoneOtp(otp);
        user.setPhoneOtpFor(number);
        user.setPhoneOtpExpiresAt(LocalDateTime.now().plusMinutes(10));
        userRepository.save(user);

        outsideCalls.afterSave("phone code text",
                () -> sosService.sendSmsPublic(number, "Your Towinly verification code is: " + otp));
    }

    private static void refuseWhileCodesAreLocked(User user) {
        if (user.getPhoneOtpLockedAt() != null &&
                user.getPhoneOtpLockedAt().plusMinutes(LOCKOUT_MINUTES).isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("Too many attempts. Try again in 15 minutes.");
        }
    }

    // A wrong code throws, and the count of wrong codes has to survive that.
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void confirmPhoneOtp(UUID userId, String otp) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("Invalid request."));

        refuseWhileCodesAreLocked(user);
        if (user.getPhoneOtpLockedAt() != null) {
            user.setPhoneOtpLockedAt(null);
            user.setPhoneOtpAttempts(0);
        }

        boolean sentToAnotherNumber = user.getPhoneOtp() != null
                && !Objects.equals(user.getPhoneOtpFor(), user.getPhone());
        if (sentToAnotherNumber || user.getPhoneOtpExpiresAt() == null ||
                user.getPhoneOtpExpiresAt().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("Verification code has expired. Request a new one.");
        }

        if (user.getPhoneOtp() == null || !user.getPhoneOtp().equals(otp)) {
            int attempts = user.getPhoneOtpAttempts() + 1;
            user.setPhoneOtpAttempts(attempts);
            if (attempts >= MAX_OTP_ATTEMPTS) {
                user.setPhoneOtpLockedAt(LocalDateTime.now());
                user.setPhoneOtp(null);
            }
            userRepository.save(user);
            throw new IllegalArgumentException("Invalid or expired code.");
        }

        user.setPhoneVerified(true);
        user.setPhoneOtp(null);
        user.setPhoneOtpFor(null);
        user.setPhoneOtpExpiresAt(null);
        user.setPhoneOtpAttempts(0);
        user.setPhoneOtpLockedAt(null);
        userRepository.save(user);
        trustScoreService.recalculate(userId);
    }
}
