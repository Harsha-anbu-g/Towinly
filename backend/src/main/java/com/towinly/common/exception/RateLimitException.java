package com.towinly.common.exception;

/**
 * Thrown when a client exceeds an allowed request rate (login brute-force or
 * per-IP auth flooding). Mapped to HTTP 429 by GlobalExceptionHandler.
 */
public class RateLimitException extends RuntimeException {
    private final String code;

    public RateLimitException(String message) {
        this(message, null);
    }

    public RateLimitException(String message, String code) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
