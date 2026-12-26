package com.towinly.common.service;

import com.towinly.common.entity.User;
import com.towinly.common.repository.UserRepository;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Resolves a user by the same exact identifier rules the login form uses:
 * email (contains @), phone (digits, normalized), otherwise username.
 * Extracted from AuthService so features like family requests reuse the
 * login lookup semantics instead of re-implementing them. Static on purpose —
 * callers already hold a UserRepository, so no extra bean wiring is needed.
 */
public final class UserIdentifierResolver {

    private UserIdentifierResolver() {
    }

    public static Optional<User> resolve(UserRepository userRepository, String identifier) {
        if (identifier.contains("@")) {
            return byEmail(userRepository, identifier);
        }
        // Phone numbers may be typed with spaces, dashes, or parens — strip them so the
        // value matches how it was stored at registration. Phone verification is a trust
        // signal, not an auth gate: the password is what proves identity, so an account
        // can sign in by phone before its number is OTP-verified.
        String phone = identifier.replaceAll("[\\s().-]", "");
        if (phone.startsWith("+") || phone.matches("\\d{10,15}")) {
            return userRepository.findByPhone(phone).or(() -> byPossiblePhone(userRepository, phone))
                    .or(() -> byUsername(userRepository, identifier));
        }
        return byUsername(userRepository, identifier);
    }

    private static Optional<User> byUsername(UserRepository userRepository, String typed) {
        return userRepository.findByUsername(typed)
                .or(() -> userRepository.findByUsername(typed.toLowerCase(Locale.ROOT)));
    }

    /** A number typed without its country code, when only one account can be meant. */
    private static Optional<User> byPossiblePhone(UserRepository userRepository, String phone) {
        List<User> matches = PhoneNumbers.possible(phone).stream()
                .map(userRepository::findByPhone)
                .flatMap(Optional::stream)
                .toList();
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    /** The exact address first, then the same address in other capitals when only one account has it. */
    public static Optional<User> byEmail(UserRepository userRepository, String email) {
        if (email == null) return Optional.empty();
        String typed = email.trim();
        return userRepository.findByEmail(typed).or(() -> {
            List<User> matches = userRepository.findAllByEmailIgnoreCase(typed);
            return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
        });
    }
}
