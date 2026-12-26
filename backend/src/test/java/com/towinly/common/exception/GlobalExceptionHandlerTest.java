package com.towinly.common.exception;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.auth.dto.RegisterRequest;
import com.towinly.common.dto.ErrorResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.sql.SQLException;
import java.time.DateTimeException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void missingResource_returns404NotBadRequest() {
        ResponseEntity<ErrorResponse> response = handler.handleIllegalArgument(
                new IllegalArgumentException("Need not found: 4a1c2f00-0000-0000-0000-000000000000"));

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        // The raw message (with the internal id) must not be echoed back.
        assertThat(response.getBody().getMessage()).doesNotContain("4a1c2f00");
    }

    @Test
    void missingUser_returns404() {
        ResponseEntity<ErrorResponse> response = handler.handleIllegalArgument(
                new IllegalArgumentException("User not found"));

        assertThat(response.getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void businessRuleViolation_stays400WithSafeMessage() {
        ResponseEntity<ErrorResponse> response = handler.handleIllegalArgument(
                new IllegalArgumentException("Username already taken"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().getMessage()).contains("Username already taken");
    }

    @Test
    void unknownMessage_stays400AndIsNotEchoed() {
        ResponseEntity<ErrorResponse> response = handler.handleIllegalArgument(
                new IllegalArgumentException("java.sql.SQLException: internal detail"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().getMessage()).isEqualTo("Invalid request.");
    }

    @Test
    void aFailedSaveIsOnlyCalledADuplicateWhenItIsOne() {
        assertThat(GlobalExceptionHandler.duplicateMessage("ERROR: duplicate key value violates unique constraint \"other\""))
                .isEqualTo("A duplicate value already exists.");
        assertThat(GlobalExceptionHandler.duplicateMessage("ERROR: invalid byte sequence for encoding \"UTF8\": 0x00"))
                .isEqualTo("We couldn't save that. Please check it and try again.");
    }

    @Test
    void aRateLimit_keepsItsWordsAndStatus_andPassesItsCodeOn() {
        ResponseEntity<ErrorResponse> response = handler.handleRateLimit(new RateLimitException("Resting.", "ASK_AI_DAY_LIMIT"));

        assertThat(response.getStatusCode().value()).isEqualTo(429);
        assertThat(response.getBody().getMessage()).isEqualTo("Resting.");
        assertThat(response.getBody().getCode()).isEqualTo("ASK_AI_DAY_LIMIT");
        assertThat(handler.handleRateLimit(new RateLimitException("Slow down.")).getBody().getCode()).isNull();
    }

    @Test
    void theLogNamesTheFieldAndTheKindOfMistakeButNeverWhatWasTyped(CapturedOutput log) throws Exception {
        ObjectMapper json = new ObjectMapper().findAndRegisterModules();
        for (String body : new String[] {"{\"dateOfBirth\":\"14 May 1953\"}", "{\"dateOfBirth\": 14 May 1953"}) {
            JsonProcessingException unread = catchThrowableOfType(JsonProcessingException.class,
                    () -> json.readValue(body, RegisterRequest.class));
            handler.handleUnreadableBody(new HttpMessageNotReadableException("JSON parse error: " + unread.getMessage(),
                    unread, new MockHttpInputMessage(new byte[0])));
        }
        handler.handleUnreadableValue(new MethodArgumentTypeMismatchException("14 May 1953", UUID.class, "userId", null,
                new IllegalArgumentException("Invalid UUID string: 14 May 1953")));
        handler.handleIllegalArgument(new IllegalArgumentException("Invalid UUID string: 14 May 1953"));
        handler.handleIllegalState(new IllegalStateException("Duplicate key 14 May 1953"));
        handler.handleDataIntegrity(new DataIntegrityViolationException("could not save",
                new SQLException("invalid input syntax for type date: \"14 May 1953\"", "22007")));
        handler.handleRuntime(new IllegalCallerException("outer 14 May 1953", new DateTimeException("Text '14 May 1953' is no date")));

        assertThat(log.getAll()).contains("InvalidFormatException in dateOfBirth", "in userId", "SQL state 22007",
                "IllegalCallerException", "DateTimeException").doesNotContain("14 May");
    }

    @Test
    void aBrokenRuleIsStillNamedInTheLog(CapturedOutput log) {
        handler.handleDataIntegrity(new DataIntegrityViolationException("could not save",
                new SQLException("null value in column \"role\" violates not-null constraint", "23502")));

        assertThat(log.getAll()).contains("not-null constraint");
    }

    @Test
    void textTheDatabaseCannotKeepIsTheCallersMistake() {
        var zero = new org.hibernate.exception.DataException("no", new SQLException("invalid byte sequence", "22021"));
        var other = new org.hibernate.exception.DataException("no", new SQLException("division by zero", "22012"));

        assertThat(handler.handleUnstorableText(zero).getStatusCode().value()).isEqualTo(400);
        assertThat(handler.handleUnstorableText(other).getStatusCode().value()).isEqualTo(500);
    }

    @Test
    void onlyABodyWeCouldNotReadIsTheCallersMistake() throws Exception {
        var mapper = new ObjectMapper();
        var read = com.fasterxml.jackson.databind.exc.InvalidDefinitionException.from(
                mapper.createParser("{}"), "no", mapper.constructType(String.class));
        var write = com.fasterxml.jackson.databind.exc.InvalidDefinitionException.from(
                mapper.createGenerator(new java.io.StringWriter()), "no", mapper.constructType(String.class));

        assertThat(handler.handleUnfittingBody(
                new org.springframework.http.converter.HttpMessageConversionException("no", read)).getStatusCode().value()).isEqualTo(400);
        assertThat(handler.handleUnfittingBody(
                new org.springframework.http.converter.HttpMessageConversionException("no", write)).getStatusCode().value()).isEqualTo(500);
    }
}
