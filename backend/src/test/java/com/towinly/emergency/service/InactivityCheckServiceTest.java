package com.towinly.emergency.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.emergency.repository.EmergencyContactRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InactivityCheckServiceTest {

    @Mock UserRepository userRepository;
    @Mock EmergencyContactRepository contactRepository;
    @Mock SosService sosService;

    @InjectMocks InactivityCheckService inactivityCheckService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(sosService.textQuietDays(any(), any(), anyLong())).thenReturn(true);
        when(sosService.recordQuietDays(any(), anyLong())).thenReturn(true);
    }

    private User quietFor(int days) {
        User elder = User.builder().id(UUID.randomUUID()).role(UserRole.ELDER)
                .lastSeenAt(LocalDateTime.now().minusDays(days).minusHours(1)).build();
        when(userRepository.findInactiveElders(any(LocalDateTime.class))).thenReturn(List.of(elder));
        return elder;
    }

    private EmergencyContact contact(User elder, int days, LocalDateTime toldAt) {
        return EmergencyContact.builder().id(UUID.randomUUID()).elder(elder).name("Kin").phone("+15145550123")
                .inactivityDays(days).inactivityAlertedAt(toldAt).build();
    }

    private void contacts(User elder, EmergencyContact... contacts) {
        when(contactRepository.findByElderId(elder.getId())).thenReturn(List.of(contacts));
    }

    @Test
    void eachContactIsToldAfterTheDaysTheElderChose() {
        User elder = quietFor(3);
        EmergencyContact afterTwo = contact(elder, 2, null);
        EmergencyContact afterFourteen = contact(elder, 14, null);
        contacts(elder, afterTwo, afterFourteen);

        inactivityCheckService.checkInactiveElders();

        verify(sosService).textQuietDays(elder, afterTwo, 3);
        verify(contactRepository).markInactivityAlerted(eq(afterTwo.getId()), any());
        verify(sosService, never()).textQuietDays(eq(elder), eq(afterFourteen), anyLong());
        verify(sosService, never()).recordQuietDays(any(), anyLong());
    }

    @Test
    void familyIsToldAfterFiveDays() {
        User elder = quietFor(5);

        inactivityCheckService.checkInactiveElders();

        verify(sosService).recordQuietDays(elder, 5);
        verify(userRepository).markInactivityAlerted(eq(elder.getId()), any());
    }

    @Test
    void aTextThatFailedIsNotMarkedSoTomorrowTriesAgain() {
        User elder = quietFor(6);
        EmergencyContact unlucky = contact(elder, 5, null);
        EmergencyContact lucky = contact(elder, 5, null);
        contacts(elder, unlucky, lucky);
        when(sosService.textQuietDays(elder, unlucky, 6)).thenReturn(false);
        when(sosService.recordQuietDays(elder, 6)).thenReturn(false);

        inactivityCheckService.checkInactiveElders();

        verify(contactRepository, never()).markInactivityAlerted(eq(unlucky.getId()), any());
        verify(contactRepository).markInactivityAlerted(eq(lucky.getId()), any());
        verify(userRepository, never()).markInactivityAlerted(any(), any());
    }

    @Test
    void nobodyIsToldTwiceInAWeekAboutTheSameQuietSpell() {
        User elder = quietFor(12);
        elder.setInactivityAlertedAt(LocalDateTime.now().minusDays(3));
        EmergencyContact toldLately = contact(elder, 5, LocalDateTime.now().minusDays(3));
        EmergencyContact toldLongAgo = contact(elder, 5, LocalDateTime.now().minusDays(8));
        contacts(elder, toldLately, toldLongAgo);

        inactivityCheckService.checkInactiveElders();

        verify(sosService, never()).recordQuietDays(any(), anyLong());
        verify(sosService, never()).textQuietDays(eq(elder), eq(toldLately), anyLong());
        verify(sosService).textQuietDays(elder, toldLongAgo, 12);
    }

    @Test
    void aNewQuietSpellIsNewNews() {
        User elder = quietFor(2);
        EmergencyContact contact = contact(elder, 2, LocalDateTime.now().minusDays(4));
        contacts(elder, contact);

        inactivityCheckService.checkInactiveElders();

        verify(sosService).textQuietDays(elder, contact, 2);
    }

    @Test
    void oneFailureDoesNotStopTheOthers() {
        User elder = quietFor(6);
        EmergencyContact broken = contact(elder, 5, null);
        EmergencyContact healthy = contact(elder, 5, null);
        contacts(elder, broken, healthy);
        when(sosService.recordQuietDays(any(), anyLong())).thenThrow(new RuntimeException("db hiccup"));
        when(sosService.textQuietDays(elder, broken, 6)).thenThrow(new RuntimeException("db hiccup"));

        inactivityCheckService.checkInactiveElders();

        verify(contactRepository).markInactivityAlerted(eq(healthy.getId()), any());
    }
}
