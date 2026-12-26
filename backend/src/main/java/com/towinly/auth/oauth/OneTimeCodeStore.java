package com.towinly.auth.oauth;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory, single-use code store for the OAuth2 hand-off.
 * Each code is consumed on first read and expires after TTL.
 * Safe for a single Railway instance; replace the map with Redis if scaling out.
 */
@Component
public class OneTimeCodeStore {

    private record Entry(String payload, Instant expiresAt, int refusals) {}

    private final ConcurrentHashMap<String, Entry> store = new ConcurrentHashMap<>();
    private static final Duration TTL = Duration.ofMinutes(15);
    private static final int MAX_REFUSALS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    public String store(String payload) {
        store.values().removeIf(entry -> entry.expiresAt().isBefore(Instant.now()));
        String code = generateCode();
        store.put(code, new Entry(payload, Instant.now().plus(TTL), 0));
        return code;
    }

    public Optional<String> consume(String code) {
        if (code == null) return Optional.empty();
        Entry entry = store.remove(code);
        if (entry == null || entry.expiresAt().isBefore(Instant.now())) return Optional.empty();
        return Optional.of(entry.payload());
    }

    /** Reads a code without using it up, so a mistake in the form can be corrected and sent again. */
    public Optional<String> peek(String code) {
        Entry entry = code == null ? null : store.get(code);
        if (entry == null || entry.expiresAt().isBefore(Instant.now())) return Optional.empty();
        return Optional.of(entry.payload());
    }

    /**
     * Counts one refused answer against a code and drops the code at the fifth.
     * @return false when the code is already gone, so the answer must not be given either
     */
    public boolean countRefusal(String code) {
        boolean[] known = {false};
        store.computeIfPresent(code, (k, entry) -> {
            known[0] = true;
            int refusals = entry.refusals() + 1;
            return refusals < MAX_REFUSALS ? new Entry(entry.payload(), entry.expiresAt(), refusals) : null;
        });
        return known[0];
    }

    private String generateCode() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
