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
}
