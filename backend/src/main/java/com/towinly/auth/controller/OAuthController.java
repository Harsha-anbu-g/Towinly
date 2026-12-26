package com.towinly.auth.controller;

import com.towinly.auth.dto.AuthResponse;
import com.towinly.auth.dto.OAuthCompleteRequest;
import com.towinly.auth.dto.OAuthExchangeRequest;
import com.towinly.auth.dto.OAuthExchangeResponse;
import com.towinly.auth.security.IpRateLimiter;
import com.towinly.auth.service.OAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth/oauth")
@RequiredArgsConstructor
public class OAuthController {

    private final OAuthService oauthService;
    private final IpRateLimiter ipRateLimiter;

    /** Frontend calls this immediately on the /auth/callback page with the short-lived code. */
    @PostMapping("/exchange")
    public ResponseEntity<OAuthExchangeResponse> exchange(@Valid @RequestBody OAuthExchangeRequest request,
                                                          HttpServletRequest http) {
        ipRateLimiter.check(http);
        return ResponseEntity.ok(oauthService.exchange(request.getCode()));
    }

    /** New Google users call this after filling in role + phone on the finish-setup screen. */
    @PostMapping("/complete")
    public ResponseEntity<AuthResponse> complete(@Valid @RequestBody OAuthCompleteRequest request,
                                                 HttpServletRequest http) {
        ipRateLimiter.check(http);
        return ResponseEntity.ok(oauthService.complete(request));
    }
}
