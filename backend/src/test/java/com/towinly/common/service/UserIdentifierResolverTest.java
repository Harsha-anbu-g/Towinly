package com.towinly.common.service;

import com.towinly.common.entity.User;
import com.towinly.common.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UserIdentifierResolverTest {

    private final UserRepository users = mock(UserRepository.class);
    private final User rose = User.builder().username("rose").phone("+16475550123").build();

    @ParameterizedTest
    @ValueSource(strings = {"+16475550123", "647 555 0123", "(647) 555-0123", "647.555.0123", "+1.647.555.0123", "16475550123"})
    void findsAnAccountHoweverItsNumberIsTyped(String typed) {
        when(users.findByPhone("+16475550123")).thenReturn(Optional.of(rose));

        assertThat(UserIdentifierResolver.resolve(users, typed)).contains(rose);
    }

    @Test
    void neverGuessesBetweenTwoCountries() {
        when(users.findByPhone("+16475550123")).thenReturn(Optional.of(rose));
        when(users.findByPhone("+916475550123")).thenReturn(Optional.of(new User()));

        assertThat(UserIdentifierResolver.resolve(users, "647 555 0123")).isEmpty();
    }

    @Test
    void aUsernameMadeOfDigitsIsFoundWhenNoPhoneMatches() {
        User digits = User.builder().username("6475550123").build();
        when(users.findByUsername("6475550123")).thenReturn(Optional.of(digits));
        assertThat(UserIdentifierResolver.resolve(users, "6475550123")).contains(digits);

        when(users.findByPhone("+16475550123")).thenReturn(Optional.of(rose));
        assertThat(UserIdentifierResolver.resolve(users, "6475550123")).contains(rose);
    }

    @Test
    void capitalsInAUsernameDoNotMatterButTheExactSpellingWins() {
        when(users.findByUsername("rose")).thenReturn(Optional.of(rose));
        assertThat(UserIdentifierResolver.resolve(users, "Rose")).contains(rose);

        User exact = User.builder().username("Rose").build();
        when(users.findByUsername("Rose")).thenReturn(Optional.of(exact));
        assertThat(UserIdentifierResolver.resolve(users, "Rose")).contains(exact);
    }
}
