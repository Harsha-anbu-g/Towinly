package com.towinly.streak.controller;

import com.towinly.streak.dto.StreakResponse;
import com.towinly.streak.service.StreakService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/streaks")
@RequiredArgsConstructor
public class StreakController {

    private final StreakService streakService;

    @GetMapping("/me")
    public ResponseEntity<StreakResponse> getMyStreak(Authentication auth, @RequestParam(required = false) LocalDate date) {
        UUID userId = UUID.fromString(auth.getName());
        return ResponseEntity.ok(streakService.getStreak(userId, date));
    }

    @PostMapping("/checkin")
    public ResponseEntity<StreakResponse> checkIn(Authentication auth, @RequestParam(required = false) LocalDate date) {
        UUID userId = UUID.fromString(auth.getName());
        return ResponseEntity.ok(streakService.checkIn(userId, date));
    }
}
