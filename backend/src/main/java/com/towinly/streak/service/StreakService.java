package com.towinly.streak.service;

import com.towinly.streak.dto.StreakResponse;
import com.towinly.streak.entity.UserStreak;
import com.towinly.streak.repository.UserStreakRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StreakService {

    private final UserStreakRepository streakRepository;

    @Transactional
    public StreakResponse checkIn(UUID userId, LocalDate theirDate) {
        // A first-ever check-in tapped twice would insert two rows for one person.
        streakRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("streak", userId));
        UserStreak streak = streakRepository.findByUserId(userId)
                .orElseGet(() -> UserStreak.builder().userId(userId).build());

        LocalDate today = theirDay(theirDate);

        if (streak.getLastCheckinDate() != null && !today.isAfter(streak.getLastCheckinDate())) {
            return toResponse(streak, true);
        }

        if (streak.getLastCheckinDate() != null &&
                streak.getLastCheckinDate().equals(today.minusDays(1))) {
            streak.setCurrentStreak(streak.getCurrentStreak() + 1);
        } else {
            streak.setCurrentStreak(1);
        }

        if (streak.getCurrentStreak() > streak.getLongestStreak()) {
            streak.setLongestStreak(streak.getCurrentStreak());
        }

        streak.setLastCheckinDate(today);
        streakRepository.save(streak);

        return toResponse(streak, false);
    }

    public StreakResponse getStreak(UUID userId, LocalDate theirDate) {
        UserStreak streak = streakRepository.findByUserId(userId)
                .orElseGet(() -> UserStreak.builder().userId(userId)
                        .currentStreak(0).longestStreak(0).build());
        LocalDate today = theirDay(theirDate);
        LocalDate last = streak.getLastCheckinDate();
        StreakResponse response = toResponse(streak, last != null && !today.isAfter(last));
        // A day was missed, so the run is over even before they check in again.
        if (last != null && last.isBefore(today.minusDays(1))) response.setCurrentStreak(0);
        return response;
    }

    /** Their own calendar day when it is one that exists somewhere right now, otherwise the server's. */
    private static LocalDate theirDay(LocalDate theirDate) {
        LocalDate serverDay = LocalDate.now(ZoneOffset.UTC);
        boolean possible = theirDate != null
                && !theirDate.isBefore(serverDay.minusDays(1)) && !theirDate.isAfter(serverDay.plusDays(1));
        return possible ? theirDate : serverDay;
    }

    private StreakResponse toResponse(UserStreak s, boolean alreadyCheckedIn) {
        return StreakResponse.builder()
                .currentStreak(s.getCurrentStreak())
                .longestStreak(s.getLongestStreak())
                .lastCheckinDate(s.getLastCheckinDate())
                .alreadyCheckedIn(alreadyCheckedIn)
                .build();
    }
}
