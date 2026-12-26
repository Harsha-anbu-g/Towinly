package com.towinly.emergency.service;

import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.exception.RateLimitException;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.emergency.security.SosRateLimiter;
import com.towinly.family.entity.FamilyAlert;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyAlertRepository;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.notification.service.ExpoPushService;
import com.twilio.Twilio;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.rest.api.v2010.account.MessageCreator;
import com.twilio.type.PhoneNumber;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * US-007: family alerts are in-app rows in family_alerts — never email, never SMS.
 * The legacy emergency_contacts SMS path stays exactly as it was.
 */
class SosServiceFamilyAlertsTest {

    @Mock EmergencyContactService contactService;
    @Mock SosRateLimiter sosRateLimiter;
    @Mock FamilyLinkRepository familyLinkRepository;
    @Mock FamilyAlertRepository familyAlertRepository;
    @Mock ConnectionRepository connectionRepository;
    @Mock UserRepository userRepository;
    @Mock ExpoPushService expoPushService;
    @Mock BlockService blockService;

    @org.mockito.Spy com.towinly.emergency.security.NoticeTextLimiter noticeTextLimiter = new com.towinly.emergency.security.NoticeTextLimiter();
    @org.mockito.Spy com.towinly.common.service.OutsideCalls outsideCalls = new com.towinly.common.service.OutsideCalls(Runnable::run);
    @Mock com.towinly.profile.repository.ElderProfileRepository elderProfileRepository;
    @Mock com.towinly.profile.repository.HelperProfileRepository helperProfileRepository;
    @InjectMocks SosService sosService;

    UUID elderId = UUID.randomUUID();
    User elder;
    List<UUID> familyIds = List.of();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        ReflectionTestUtils.setField(sosService, "textThreads", (java.util.concurrent.Executor) Runnable::run);
        ReflectionTestUtils.setField(sosService, "accountSid", "");
        ReflectionTestUtils.setField(sosService, "authToken", "");
        ReflectionTestUtils.setField(sosService, "fromNumber", "");
        elder = User.builder().id(elderId).username("marge").fullName("Marge Elder").build();
        when(userRepository.getReferenceById(elderId)).thenReturn(elder);
        when(userRepository.findById(elderId)).thenReturn(Optional.of(elder));
        when(contactService.getContactEntities(elderId)).thenReturn(List.of());
    }

    private void activeLinks(long count) {
        // Only ACTIVE links gate family alerts (pending/declined/revoked never do).
        when(familyLinkRepository.countByElderIdAndStatusIn(eq(elderId), anyCollection()))
                .thenReturn(count);
        List<FamilyLink> links = new ArrayList<>();
        for (long i = 0; i < count; i++) {
            links.add(FamilyLink.builder()
                    .elder(elder)
                    .familyUser(User.builder().id(UUID.randomUUID()).build())
                    .status(FamilyLinkStatus.ACTIVE)
                    .build());
        }
        familyIds = links.stream().map(link -> link.getFamilyUser().getId()).toList();
        when(familyLinkRepository.findByElderIdAndStatus(elderId, FamilyLinkStatus.ACTIVE)).thenReturn(links);
    }

    private FamilyAlert savedAlert() {
        ArgumentCaptor<FamilyAlert> captor = ArgumentCaptor.forClass(FamilyAlert.class);
        verify(familyAlertRepository).save(captor.capture());
        return captor.getValue();
    }

    // ── triggerSos ───────────────────────────────────────────────────────────

    @Test
    void triggerSos_withActiveLink_writesOneSosAlertRow() {
        activeLinks(1);

        sosService.triggerSos(elderId);

        FamilyAlert alert = savedAlert();
        assertThat(alert.getType()).isEqualTo("SOS");
        assertThat(alert.getElder().getId()).isEqualTo(elderId);
        assertThat(alert.getBody()).containsIgnoringCase("help");
    }

    @Test
    void triggerSos_withActiveLinkButNoEmergencyContacts_stillWritesTheRow() {
        // Family alerts don't depend on the legacy SMS contact list at all.
        activeLinks(1);

        assertThatCode(() -> sosService.triggerSos(elderId)).doesNotThrowAnyException();

        assertThat(savedAlert().getType()).isEqualTo("SOS");
    }

    @Test
    void triggerSos_withOnlyAFamilyAlert_countsAsReachingSomeone() {
        activeLinks(2);

        SosService.SosOutcome outcome = sosService.triggerSos(elderId);

        assertThat(outcome.familyAlerted()).isTrue();
        assertThat(outcome.contactsTexted()).isZero();
        assertThat(outcome.reachedAnyone()).isTrue();
        verify(sosRateLimiter, never()).reachedNoOne(any());
    }

    // ── an SOS also rings the family's phones ───────────────────────────────

    @Test
    void triggerSos_pingsThePhoneOfEveryFamilyMember() {
        activeLinks(2);

        sosService.triggerSos(elderId);

        // Name on top, a fixed sentence under it, like every other ping.
        for (UUID familyId : familyIds) {
            verify(expoPushService).sendToUser(eq(familyId), eq("Marge Elder"),
                    contains("SOS"), eq(Map.of("type", "family_alert")));
        }
    }

    @Test
    void triggerSos_doesNotPingAFamilyMemberBehindABlock() {
        activeLinks(2);
        UUID blocked = familyIds.get(0);
        when(blockService.hiddenFor(elderId)).thenReturn(Set.of(blocked));

        SosService.SosOutcome outcome = sosService.triggerSos(elderId);

        verify(expoPushService, never()).sendToUser(eq(blocked), any(), any(), any());
        verify(expoPushService).sendToUser(eq(familyIds.get(1)), any(), any(), any());
        assertThat(outcome.familyAlerted()).isTrue();
    }

    @Test
    void triggerSos_whenNoFamilyMemberCanSeeTheAlert_doesNotCountAsReachingAnyone() {
        // The only family member is behind a block, and FamilyService.getAlerts hides
        // the alert from them, so no row is written that would turn up later.
        activeLinks(1);
        when(blockService.hiddenFor(elderId)).thenReturn(Set.copyOf(familyIds));

        SosService.SosOutcome outcome = sosService.triggerSos(elderId);

        assertThat(outcome.familyAlerted()).isFalse();
        assertThat(outcome.reachedAnyone()).isFalse();
        verify(familyAlertRepository, never()).save(any());
        verify(expoPushService, never()).sendToUser(any(), any(), any(), any());
        verify(sosRateLimiter).reachedNoOne(elderId);
    }

    @Test
    void onlyAnSosPingsFamilyPhones() {
        // A quiet spell, a first meeting and a reunion are news, not an emergency.
        activeLinks(1);

        sosService.recordQuietDays(elder, 5);

        verifyNoInteractions(expoPushService);
    }

    @Test
    void triggerSos_withZeroLinks_writesNoRowAndDoesNotFail() {
        activeLinks(0);

        assertThatCode(() -> sosService.triggerSos(elderId)).doesNotThrowAnyException();

        verify(familyAlertRepository, never()).save(any());
    }

    @Test
    void triggerSos_whenRateLimited_writesNoRow() {
        // SosRateLimiter stays authoritative: no alert fires, no row is written.
        activeLinks(1);
        doThrow(new RateLimitException("Your alert was already sent."))
                .when(sosRateLimiter).check(elderId);

        assertThatThrownBy(() -> sosService.triggerSos(elderId))
                .isInstanceOf(RateLimitException.class);

        verify(familyAlertRepository, never()).save(any());
    }

    // ── notifyFirstMeet ──────────────────────────────────────────────────────

    private Connection connection(boolean shared) {
        User helper = User.builder().id(UUID.randomUUID())
                .username("henry").fullName("Henry Helper").build();
        return Connection.builder()
                .id(UUID.randomUUID())
                .userA(elder)
                .userB(helper)
                .sharedWithFamily(shared)
                .build();
    }

    @Test
    void notifyFirstMeet_sharedConnection_writesRowNamingTheHelper() {
        activeLinks(1);
        Connection shared = connection(true);
        when(connectionRepository.findById(shared.getId())).thenReturn(Optional.of(shared));

        sosService.notifyFirstMeet(elderId, shared.getId());

        FamilyAlert alert = savedAlert();
        assertThat(alert.getType()).isEqualTo("FIRST_MEET");
        assertThat(alert.getBody()).contains("Henry Helper");
    }

    @Test
    void notifyFirstMeet_usesTheProfileName_neverTheLogInName() {
        activeLinks(1);
        Connection shared = connection(true);
        UUID helperId = shared.getOtherUser(elderId).getId();
        when(connectionRepository.findById(shared.getId())).thenReturn(Optional.of(shared));
        when(helperProfileRepository.findByUserId(helperId)).thenReturn(Optional.of(
                com.towinly.profile.entity.HelperProfile.builder().name("Hugo Petit").build()));

        sosService.notifyFirstMeet(elderId, shared.getId());

        assertThat(savedAlert().getBody()).isEqualTo("Planned a first in-person meeting with Hugo Petit.");
    }

    @Test
    void notifyFirstMeet_unsharedConnection_writesNoRow() {
        activeLinks(1);
        Connection privateConn = connection(false);
        when(connectionRepository.findById(privateConn.getId())).thenReturn(Optional.of(privateConn));

        sosService.notifyFirstMeet(elderId, privateConn.getId());

        verify(familyAlertRepository, never()).save(any());
    }

    @Test
    void notifyFirstMeet_zeroLinks_writesNoRowEvenWhenShared() {
        activeLinks(0);
        Connection shared = connection(true);
        when(connectionRepository.findById(shared.getId())).thenReturn(Optional.of(shared));

        assertThatCode(() -> sosService.notifyFirstMeet(elderId, shared.getId()))
                .doesNotThrowAnyException();

        verify(familyAlertRepository, never()).save(any());
    }

    @Test
    void notifyFirstMeet_unknownConnection_writesNothingAndDoesNotFail() {
        activeLinks(1);
        UUID unknown = UUID.randomUUID();
        when(connectionRepository.findById(unknown)).thenReturn(Optional.empty());

        assertThatCode(() -> sosService.notifyFirstMeet(elderId, unknown))
                .doesNotThrowAnyException();

        verify(familyAlertRepository, never()).save(any());
    }

    // ── sendInactivityAlert ──────────────────────────────────────────────────

    @Test
    void recordQuietDays_writesOneRowThatSaysHowLong() {
        activeLinks(1);

        assertThat(sosService.recordQuietDays(elder, 6)).isTrue();

        FamilyAlert alert = savedAlert();
        assertThat(alert.getType()).isEqualTo("INACTIVITY");
        assertThat(alert.getElder().getId()).isEqualTo(elderId);
        assertThat(alert.getBody()).contains("6 days");
    }

    @Test
    void sendInactivityAlert_zeroLinks_writesNoRow() {
        activeLinks(0);

        assertThat(sosService.recordQuietDays(elder, 5)).isFalse();

        verify(familyAlertRepository, never()).save(any());
    }

    @Test
    void familyAlerts_neverSendSmsThemselves() {
        // Twilio unconfigured + zero emergency contacts: writing the family row
        // must not touch the SMS machinery at all (in-app only, user decision).
        activeLinks(1);

        try (MockedStatic<Twilio> twilio = mockStatic(Twilio.class);
             MockedStatic<Message> message = mockStatic(Message.class)) {

            sosService.triggerSos(elderId);

            message.verifyNoInteractions();
            twilio.verifyNoInteractions();
        }

        verify(familyAlertRepository).save(any(FamilyAlert.class));
    }
}
