package com.towinly.auth.service;

import com.towinly.common.repository.PendingRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** Removes sign-ups nobody confirmed. They stay a week after the link ran out, because "Send again" renews it. */
@Component
@RequiredArgsConstructor
public class PendingRegistrationCleanUp {

    private static final int KEPT_DAYS = 7;

    private final PendingRegistrationRepository pendingRepository;

    @Scheduled(fixedDelay = 60 * 60 * 1000L, initialDelay = 5 * 60 * 1000L)
    public void removeOldSignUps() {
        pendingRepository.deleteExpiredBefore(LocalDateTime.now().minusDays(KEPT_DAYS));
    }
}
