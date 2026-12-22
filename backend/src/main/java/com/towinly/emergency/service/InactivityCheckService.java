package com.towinly.emergency.service;

import com.towinly.common.entity.User;
import com.towinly.common.repository.UserRepository;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.emergency.repository.EmergencyContactRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Tells people when an elder has gone quiet. Each emergency contact is texted after the number
 * of days the elder chose for them, and family see it in the app after five. Nobody is marked as
 * told unless they were, so a text that failed is tried again the next day.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InactivityCheckService {

    private static final int SHORTEST_CHOICE_DAYS = 1;
    private static final int FAMILY_AFTER_DAYS = 5;
    private static final int REMIND_AFTER_DAYS = 7;

    private final UserRepository userRepository;
    private final EmergencyContactRepository contactRepository;
    private final SosService sosService;

    /** 15:00 UTC: morning across Canada and early evening in India. */
    @Scheduled(cron = "0 0 15 * * *", zone = "UTC")
    public void checkInactiveElders() {
        LocalDateTime now = LocalDateTime.now();
        for (User elder : userRepository.findInactiveElders(now.minusDays(SHORTEST_CHOICE_DAYS))) {
            tellFamily(elder, now);
            contactRepository.findByElderId(elder.getId()).forEach(contact -> tellContact(elder, contact, now));
        }
    }

    private void tellFamily(User elder, LocalDateTime now) {
        long quietDays = quietDays(elder, now);
        if (quietDays < FAMILY_AFTER_DAYS || alreadyTold(elder, elder.getInactivityAlertedAt(), now)) return;
        try {
            if (sosService.recordQuietDays(elder, quietDays)) userRepository.markInactivityAlerted(elder.getId(), now);
        } catch (RuntimeException e) {
            log.error("Failed to alert family for elder {}: {}", elder.getId(), e.getMessage());
        }
    }

    private void tellContact(User elder, EmergencyContact contact, LocalDateTime now) {
        long quietDays = quietDays(elder, now);
        if (quietDays < contact.getInactivityDays() || alreadyTold(elder, contact.getInactivityAlertedAt(), now)) return;
        try {
            if (sosService.textQuietDays(elder, contact, quietDays)) contactRepository.markInactivityAlerted(contact.getId(), now);
        } catch (RuntimeException e) {
            log.error("Failed to alert a contact of elder {}: {}", elder.getId(), e.getMessage());
        }
    }

    private static boolean alreadyTold(User elder, LocalDateTime toldAt, LocalDateTime now) {
        return toldAt != null && toldAt.isAfter(lastSeen(elder)) && toldAt.isAfter(now.minusDays(REMIND_AFTER_DAYS));
    }

    private static long quietDays(User elder, LocalDateTime now) {
        return ChronoUnit.DAYS.between(lastSeen(elder), now);
    }

    private static LocalDateTime lastSeen(User elder) {
        return elder.getLastSeenAt() != null ? elder.getLastSeenAt() : elder.getCreatedAt();
    }
}
