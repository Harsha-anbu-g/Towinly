package com.towinly.common.words;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.common.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.time.LocalDateTime;

/** A refusal sent by a filter, before any controller is reached. */
public final class Refusals {

    public static final String SOMETHING_WENT_WRONG = "Something went wrong. Please try again.";

    private Refusals() {}

    public static void write(ObjectMapper json, HttpServletRequest request, HttpServletResponse response,
            int status, String english) throws IOException {
        String message = ServerWords.in(ServerWords.languageOf(request.getHeader("Accept-Language")), english);
        response.setStatus(status);
        response.setContentType("application/json");
        json.writeValue(response.getOutputStream(), new ErrorResponse(message, status, LocalDateTime.now()));
    }
}
