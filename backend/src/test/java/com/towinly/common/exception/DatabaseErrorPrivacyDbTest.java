package com.towinly.common.exception;

import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class DatabaseErrorPrivacyDbTest {

    @Autowired UserRepository users;
    @Autowired JdbcTemplate sql;
    @Autowired GlobalExceptionHandler handler;

    @Test
    void aTakenPhoneNumberIsNeverWrittenToTheLog(CapturedOutput log) {
        String phone = "+1514" + String.format("%07d", Math.floorMod(UUID.randomUUID().hashCode(), 10_000_000));
        users.saveAndFlush(member(phone));

        DataIntegrityViolationException refused = catchThrowableOfType(DataIntegrityViolationException.class,
                () -> users.saveAndFlush(member(phone)));
        String answer = handler.handleDataIntegrity(refused).getBody().getMessage();

        assertThat(answer).isEqualTo("That phone number is already in use by another account.");
        assertThat(log.getAll()).contains("users_phone_key").doesNotContain(phone);
    }

    @Test
    void aRowMissingAValueIsNeverWrittenToTheLog(CapturedOutput log) {
        User saved = users.saveAndFlush(member(null));

        DataIntegrityViolationException refused = catchThrowableOfType(DataIntegrityViolationException.class,
                () -> sql.update("UPDATE users SET password_hash = 'private-value', role = NULL WHERE id = ?", saved.getId()));
        String answer = handler.handleDataIntegrity(refused).getBody().getMessage();

        assertThat(answer).isEqualTo("Something is missing. Please fill in every box and try again.");
        assertThat(log.getAll()).contains("not-null constraint")
                .doesNotContain(saved.getEmail()).doesNotContain("private-value");
    }

    private static User member(String phone) {
        String tag = "log" + UUID.randomUUID().toString().substring(0, 8);
        return User.builder().username(tag).email(tag + "@example.com").phone(phone)
                .passwordHash("x").role(UserRole.ELDER).build();
    }
}
