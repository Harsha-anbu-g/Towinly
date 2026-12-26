package com.towinly.common.security;

import com.towinly.auth.security.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.words.Refusals;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final org.slf4j.Logger log =
        org.slf4j.LoggerFactory.getLogger(JwtAuthFilter.class);

    private final JwtUtil jwtUtil;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain)
            throws ServletException, IOException {

        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            try {
                Claims claims = jwtUtil.extractAllClaims(token);
                String userId = claims.getSubject();
                String role = claims.get("role", String.class);
                int claimedVersion = jwtUtil.extractTokenVersion(token);
                if (userId != null) {
                    // The user row is loaded anyway for lastSeenAt, so checking
                    // isActive here is free — a suspended or deleted account
                    // loses its token immediately instead of after 24 h expiry
                    userRepository.findById(UUID.fromString(userId)).ifPresent(user -> {
                        if (claimedVersion != user.getTokenVersion()) {
                            log.warn("Token version mismatch for user {} — token issued before password change", userId);
                            return;
                        }
                        if (Boolean.TRUE.equals(user.getIsActive())) {
                            // The role comes from the row, not the token: a demotion (or a
                            // role picked at onboarding) applies on the next request instead
                            // of riding a 24 h token. The claim stays only as a fallback.
                            String effectiveRole = user.getRole() != null ? user.getRole().name() : role;
                            List<SimpleGrantedAuthority> authorities = effectiveRole != null
                                    ? List.of(new SimpleGrantedAuthority(effectiveRole))
                                    : List.of();
                            UsernamePasswordAuthenticationToken auth =
                                    new UsernamePasswordAuthenticationToken(userId, null, authorities);
                            SecurityContextHolder.getContext().setAuthentication(auth);
                            try {
                                userRepository.touchLastSeen(user.getId(), LocalDateTime.now());
                            } catch (Exception ignored) {
                                // never block the request for a lastSeenAt update
                            }
                        }
                    });
                }
            } catch (JwtException | IllegalArgumentException e) {
                log.warn("Rejected invalid JWT on {} {}: {}", request.getMethod(), request.getRequestURI(), e.getClass().getSimpleName());
            } catch (RuntimeException e) {
                // The account could not be read. Answering 401 here would log the person out.
                log.error("Could not check who is signed in on {} {}", request.getMethod(), request.getRequestURI(), e);
                Refusals.write(objectMapper, request, response, HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                        Refusals.SOMETHING_WENT_WRONG);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
