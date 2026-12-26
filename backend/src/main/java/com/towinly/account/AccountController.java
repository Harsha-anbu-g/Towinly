package com.towinly.account;

import com.towinly.common.words.ServerWords;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

/**
 * Self-service account endpoints for the signed-in user. Identity comes from the
 * JWT (auth.getName()), so a user can only ever export or delete their own data.
 */
@RestController
@RequestMapping("/api/account")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;

    /** GDPR Article 15 — a copy of your own data. The copy itself says what it leaves out. */
    @GetMapping("/export")
    public ResponseEntity<Map<String, Object>> exportData(Authentication auth,
            @RequestHeader(name = "Accept-Language", required = false) String acceptLanguage) {
        UUID userId = UUID.fromString(auth.getName());
        String language = ServerWords.languageOf(acceptLanguage);
        Map<String, Object> copy = accountService.exportUserData(userId);
        copy.put("aboutThisFile", AccountService.ABOUT_THIS_FILE.stream()
                .map(line -> ServerWords.in(language, line)).toList());
        return ResponseEntity.ok(copy);
    }

    /**
     * What deleting your account would take with it, to be shown before it happens.
     *
     * The same numbers the admin panel gets, from the same place, because the two delete
     * paths destroy exactly the same rows. Read-only and nothing is removed by calling it.
     */
    @GetMapping("/delete-preview")
    public ResponseEntity<Map<String, Object>> deletePreview(Authentication auth) {
        UUID userId = UUID.fromString(auth.getName());
        return ResponseEntity.ok(accountService.deletionWarning(userId));
    }

    /** GDPR Article 17 — permanently delete your account and all associated data. */
    @DeleteMapping
    public ResponseEntity<Void> deleteAccount(Authentication auth) {
        UUID userId = UUID.fromString(auth.getName());
        accountService.deleteOwnAccount(userId);
        return ResponseEntity.noContent().build();
    }
}
