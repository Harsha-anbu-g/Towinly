package com.towinly.assistant.service;

import com.towinly.assistant.dto.ChatRequest;
import com.towinly.assistant.guide.GuideRetriever;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.UserRole;
import com.towinly.common.service.TrustScoreService;
import com.towinly.connection.dto.ConnectionResponse;
import com.towinly.connection.service.ConnectionService;
import com.towinly.need.repository.NeedRepository;
import com.towinly.profile.dto.ProfileResponse;
import com.towinly.profile.service.ProfileService;
import com.towinly.streak.dto.StreakResponse;
import com.towinly.streak.service.StreakService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The facts Ask AI is given agree with what the person sees on their own pages. */
class AssistantServicePersonalFactsTest {

    private static final UUID ME = UUID.randomUUID();

    private LlmClient llm;
    private ProfileService profiles;
    private ConnectionService connections;
    private AssistantService service;

    @BeforeEach
    void setUp() {
        llm = mock(LlmClient.class);
        when(llm.isConfigured()).thenReturn(true);
        when(llm.complete(anyString(), anyList(), any(), any(), anyBoolean()))
                .thenReturn(Optional.of(new LlmReply("Hello.", 1, 1, 0)));
        profiles = mock(ProfileService.class);
        connections = mock(ConnectionService.class);
        StreakService streaks = mock(StreakService.class);
        when(streaks.getStreak(any(), any())).thenReturn(StreakResponse.builder().currentStreak(3).longestStreak(9).build());
        NeedRepository needs = mock(NeedRepository.class);
        when(needs.countByElderIdAndStatus(ME, NeedStatus.OPEN)).thenReturn(2L);
        service = new AssistantService(llm, profiles, streaks, connections, needs,
                mock(TrustScoreService.class), mock(AssistantSpend.class), mock(AssistantTools.class), mock(GuideRetriever.class));
    }

    /** The part of the prompt about this person. */
    private String factsFor(String role) {
        when(profiles.getProfile(ME)).thenReturn(ProfileResponse.builder().userId(ME).name("Mary Smith").role(role).build());
        ChatRequest request = new ChatRequest();
        request.setMessage("What should I do today?");
        service.answer(request, ME, "en");
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(llm).complete(prompt.capture(), anyList(), any(), any(), anyBoolean());
        String text = prompt.getValue();
        return text.substring(text.indexOf("=== ABOUT THE PERSON"));
    }

    private static ConnectionResponse with(ConnectionType type, UserRole role, boolean askedByMe) {
        return ConnectionResponse.builder().otherUserName("Rita").otherUserRole(role).type(type).initiatedByMe(askedByMe).build();
    }

    @Test
    void onlyAnElder_isToldAboutTheCheckInAndPostedRequests() {
        assertThat(factsFor("ELDER")).contains("Daily streak: 3").contains("haven't checked in today").contains("have posted: 2");
    }

    @Test
    void someoneWhoIsBoth_hasTheCheckInToo() {
        assertThat(factsFor("BOTH")).contains("Daily streak: 3");
    }

    @Test
    void aHelper_hasNoCheckIn() {
        assertThat(factsFor("HELPER")).doesNotContain("streak").doesNotContain("checked in").doesNotContain("have posted");
    }

    @Test
    void aFamilyMember_hasNoCheckIn() {
        assertThat(factsFor("FAMILY")).doesNotContain("streak").doesNotContain("checked in").doesNotContain("have posted");
    }

    @Test
    void friendsAreCountedFromTheListOnTheirOwnPages_withoutFamilyChats() {
        when(connections.getMyConnections(ME, ConnectionStatus.ACTIVE)).thenReturn(List.of(
                with(ConnectionType.SOCIAL, UserRole.HELPER, true), with(ConnectionType.PEER, UserRole.ELDER, true),
                with(ConnectionType.FAMILY, UserRole.FAMILY, false)));
        when(connections.getMyConnections(ME, ConnectionStatus.PAUSED)).thenReturn(List.of(
                with(ConnectionType.SOCIAL, UserRole.HELPER, true)));

        assertThat(factsFor("ELDER"))
                .contains("Friendships with trust steps: 1. Friends who just chat: 1. Friendships on a break: 1.");
    }

    @Test
    void requestsTheySent_areNotRequestsTheyMustAnswer() {
        when(connections.getMyConnections(ME, ConnectionStatus.PENDING)).thenReturn(List.of(
                with(ConnectionType.SOCIAL, UserRole.HELPER, true), with(ConnectionType.SOCIAL, UserRole.HELPER, true),
                with(ConnectionType.SOCIAL, UserRole.HELPER, false)));

        assertThat(factsFor("ELDER")).contains("waiting for this person's own answer: 1.")
                .contains("they sent, waiting for the other person: 2.");
    }
}
