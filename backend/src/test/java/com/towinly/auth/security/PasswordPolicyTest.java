package com.towinly.auth.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordPolicyTest {

    private final PasswordPolicy policy = new PasswordPolicy();

    @Test
    void aPasswordLongerThanTheScramblerReadsIsRefused() {
        assertThatCode(() -> policy.validate("slow tortoise ".repeat(5) + "ok", "rose", "rose@example.com")).doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.validate("slow tortoise ".repeat(5) + "yes", "rose", "rose@example.com"))
                .hasMessage("Please choose a shorter password.");
        assertThatThrownBy(() -> policy.validate("\u0b86".repeat(25), "rose", "rose@example.com"))
                .hasMessage("Please choose a shorter password.");
    }
}
