package com.towinly.connection;

import com.towinly.account.AccountService;
import com.towinly.admin.AdminService;
import com.towinly.auth.security.JwtUtil;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.NeedCategory;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.dto.ConnectionRequest;
import com.towinly.connection.dto.ConnectionResponse;
import com.towinly.connection.dto.RespondToConnectionRequest;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.connection.service.ConnectionService;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.need.dto.NeedRequest;
import com.towinly.need.repository.NeedApplicationRepository;
import com.towinly.need.repository.NeedRepository;
import com.towinly.need.service.NeedService;
import com.towinly.review.dto.ReviewRequest;
import com.towinly.review.repository.ReviewRepository;
import com.towinly.review.service.ReviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class FriendshipRulesDbTest {

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired JdbcTemplate sql;
    @Autowired UserRepository users;
    @Autowired ConnectionRepository connections;
    @Autowired ConnectionService connectionService;
    @Autowired FamilyLinkRepository familyLinks;
    @Autowired NeedService needService;
    @Autowired NeedRepository needs;
    @Autowired NeedApplicationRepository offers;
    @Autowired ReviewService reviewService;
    @Autowired ReviewRepository reviews;
    @Autowired AccountService accountService;
    @Autowired AdminService adminService;
    @Autowired com.towinly.messaging.service.MessageService messageService;
    @Autowired com.towinly.messaging.repository.MessageRepository messages;
    @Autowired com.towinly.profile.service.ProfileService profileService;
    @Autowired com.towinly.family.service.FamilyService familyService;
    @Autowired com.towinly.family.service.FamilyStandingService standings;
    @Autowired com.towinly.reunion.repository.ReunionRepository reunions;
    @Autowired com.towinly.emergency.service.SosService sosService;
    @Autowired com.towinly.family.repository.FamilyAlertRepository familyAlerts;
    @Autowired com.towinly.common.service.TrustScoreService scores;
    @Autowired com.towinly.block.service.BlockService blocks;
    @Autowired com.towinly.auth.service.AuthService authService;
    @Autowired org.springframework.cache.CacheManager caches;

    @Test
    void askingAgainAfterTheFriendshipEndedStartsFromTheBottom() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection old = friendship(helper, elder, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.TRUSTED);
        old.setBankedTrustLevel(TrustLevel.TRUSTED);
        connections.save(old);
        connectionService.endConnection(elder.getId(), old.getId());

        ConnectionResponse asked = ask(helper, elder);

        assertThat(asked.getId()).isEqualTo(old.getId());
        Connection after = reload(old);
        assertThat(after.getStatus()).isEqualTo(ConnectionStatus.PENDING);
        assertThat(after.getCurrentTrustLevel()).isEqualTo(TrustLevel.DISCOVERED);
        assertThat(after.getBankedTrustLevel()).isNull();
        assertThat(after.getInitiatedBy().getId()).isEqualTo(helper.getId());
        assertThat(after.isConfirmedByUser(elder.getId())).isFalse();
    }

    @Test
    void aPausedFriendshipIsStillAFriendship() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.PAUSED, TrustLevel.PHONE_CALL);

        assertThatThrownBy(() -> ask(helper, elder)).hasMessageStartingWith("A connection already exists");
        assertThat(connections.findAllBetweenUsers(elder.getId(), helper.getId())).hasSize(1);
    }

    @Test
    void aNoIsRespectedForAWeekButOnlyForThePersonWhoAsked() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        UUID asked = ask(helper, elder).getId();
        RespondToConnectionRequest no = new RespondToConnectionRequest();
        no.setAccept(false);
        connectionService.respond(elder.getId(), asked, no);

        assertThatThrownBy(() -> ask(helper, elder)).hasMessageStartingWith("You asked this person recently");

        sql.update("UPDATE connections SET updated_at = now() - interval '8 days' WHERE id = ?", asked);
        assertThat(ask(helper, elder).getStatus()).isEqualTo(ConnectionStatus.PENDING);
        connectionService.respond(elder.getId(), asked, no);
        assertThat(ask(elder, helper).getStatus()).isEqualTo(ConnectionStatus.PENDING);
    }

    @Test
    void askingAgainOnAnOldRowStillCountsTowardsTheDailyLimit() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection old = friendship(helper, elder, ConnectionType.SOCIAL, ConnectionStatus.ENDED, TrustLevel.DISCOVERED);
        sql.update("UPDATE connections SET created_at = now() - interval '90 days' WHERE id = ?", old.getId());

        ask(helper, elder);

        assertThat(connections.countRequestsSince(helper.getId(), java.time.LocalDateTime.now().minusDays(1))).isEqualTo(1);
    }

    @Test
    void twoPeopleWhoAreNotEldersSimplyChat() {
        assertThat(ask(member(UserRole.HELPER), member(UserRole.FAMILY)).getType()).isEqualTo(ConnectionType.PEER);
        assertThat(ask(member(UserRole.HELPER), member(UserRole.ELDER)).getType()).isEqualTo(ConnectionType.SOCIAL);
    }

    @Test
    void beingHelpedByFamilyEarnsNoTrustSteps() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        familyLinks.save(FamilyLink.builder().elder(elder).familyUser(helper).initiatedBy(elder)
                .relationship("Grandson").status(FamilyLinkStatus.ACTIVE).build());

        accept(elder, helper);

        assertThat(between(elder, helper).getType()).isEqualTo(ConnectionType.FAMILY);
    }

    @Test
    void aFamilyChatWhoseLinkEndedBecomesAnOrdinaryFriendshipWhenTheyHelp() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        friendship(elder, helper, ConnectionType.FAMILY, ConnectionStatus.ACTIVE, TrustLevel.DISCOVERED);

        accept(elder, helper);

        assertThat(between(elder, helper).getType()).isEqualTo(ConnectionType.SERVICE);
    }

    @Test
    void helpingAFriendKeepsTheStepOneOfThemAlreadyConfirmed() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection friends = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.PHONE_CALL);
        friends.setConfirmedByUser(elder.getId(), true);
        connections.save(friends);

        accept(elder, helper);

        Connection after = reload(friends);
        assertThat(after.isConfirmedByUser(elder.getId())).isTrue();
        assertThat(after.getCurrentTrustLevel()).isEqualTo(TrustLevel.PHONE_CALL);
        assertThat(after.getType()).isEqualTo(ConnectionType.SOCIAL);
    }

    @Test
    void whenTheChosenHelperLeavesTheRequestOpensAgainAndScoresFollow() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        User other = member(UserRole.HELPER);
        UUID needId = need(elder);
        needService.apply(helper.getId(), needId, null);
        needService.apply(other.getId(), needId, null);
        needService.acceptHelper(elder.getId(), needId, helper.getId());
        sql.update("UPDATE users SET trust_score = 88 WHERE id = ?", elder.getId());

        accountService.deleteOwnAccount(helper.getId());

        assertThat(needs.findById(needId).orElseThrow().getStatus()).isEqualTo(NeedStatus.OPEN);
        assertThat(needService.acceptHelper(elder.getId(), needId, other.getId()).getStatus()).isEqualTo(NeedStatus.ASSIGNED);
        assertThat(users.findById(elder.getId()).orElseThrow().getTrustScore()).isLessThan(88);
    }

    @Test
    void removingAFinishedRequestKeepsWhatPeopleSaid() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        UUID needId = need(elder);
        needService.apply(helper.getId(), needId, null);
        needService.acceptHelper(elder.getId(), needId, helper.getId());
        needService.complete(elder.getId(), needId);
        Connection friends = between(elder, helper);
        friends.setCurrentTrustLevel(TrustLevel.TRUSTED);
        connections.save(friends);
        ReviewRequest kind = new ReviewRequest();
        kind.setRevieweeId(helper.getId());
        kind.setNeedId(needId);
        kind.setRating(5);
        reviewService.submitReview(elder.getId(), kind);

        adminService.deleteNeed(needId);

        assertThat(needs.findById(needId)).isEmpty();
        assertThat(reviews.findByReviewerIdOrderByCreatedAtDesc(elder.getId())).hasSize(1);
    }

    @Test
    void aBlockedPersonsRequestsNeverLeaveAShortPage() {
        User elder = member(UserRole.ELDER);
        UUID needId = need(elder);
        var page = org.springframework.data.domain.PageRequest.of(0, 1);
        assertThat(needs.findVisibleByStatus(NeedStatus.OPEN, List.of(UUID.randomUUID()), page))
                .singleElement().extracting(n -> n.getId()).isEqualTo(needId);
        assertThat(needs.findVisibleByStatus(NeedStatus.OPEN, List.of(elder.getId()), page))
                .noneMatch(n -> n.getElder().getId().equals(elder.getId()));
    }

    @Test
    void mistakesInARequestAreAnsweredPlainlyAndNeverAsAServerFault() throws Exception {
        User elder = member(UserRole.ELDER);
        String signedIn = "Bearer " + jwtUtil.generateToken(elder.getId().toString(), elder.getEmail(),
                elder.getRole().name(), elder.getTokenVersion(), true);

        expect(get("/api/needs/not-an-id"), signedIn, 400);
        expect(get("/api/nothing-here"), signedIn, 404);
        expect(patch("/api/needs/mine"), signedIn, 405);
        expect(post("/api/needs").contentType(MediaType.TEXT_PLAIN).content("x"), signedIn, 415);
        expect(json("{\"title\":\"Milk\",\"category\":\"ERRANDS\",\"urgency\":null,\"schedule\":null}"), signedIn, 200, 201);
        mvc.perform(json("{\"title\":\"" + "x".repeat(300) + "\",\"category\":\"ERRANDS\"}").header("Authorization", signedIn))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", startsWith("Please use 200 characters or fewer")));
    }

    private static MockHttpServletRequestBuilder json(String body) {
        return post("/api/needs").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private void expect(MockHttpServletRequestBuilder request, String signedIn, Integer... allowed) throws Exception {
        assertThat(mvc.perform(request.header("Authorization", signedIn)).andReturn().getResponse().getStatus())
                .isIn((Object[]) allowed);
    }

    private void accept(User elder, User helper) {
        UUID needId = need(elder);
        needService.apply(helper.getId(), needId, null);
        needService.acceptHelper(elder.getId(), needId, helper.getId());
    }

    private UUID need(User elder) {
        NeedRequest request = new NeedRequest();
        request.setTitle("Groceries");
        request.setCategory(NeedCategory.ERRANDS);
        return needService.postNeed(elder.getId(), request).getId();
    }

    private ConnectionResponse ask(User from, User to) {
        ConnectionRequest request = new ConnectionRequest();
        request.setTargetUserId(to.getId());
        return connectionService.sendRequest(from.getId(), request);
    }

    private Connection between(User a, User b) {
        return connections.findAllBetweenUsers(a.getId(), b.getId()).get(0);
    }

    private Connection reload(Connection connection) {
        return connections.findById(connection.getId()).orElseThrow();
    }

    private Connection friendship(User a, User b, ConnectionType type, ConnectionStatus status, TrustLevel level) {
        return connections.save(Connection.builder().userA(a).userB(b).initiatedBy(a)
                .type(type).status(status).currentTrustLevel(level).build());
    }

    private User member(UserRole role) {
        String name = "fr" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(role).emailVerified(true).build());
    }

    @Test
    void anElderCanAlwaysLeaveEvenWithAReviewOnAFinishedRequest() {
        for (boolean helperWrites : new boolean[]{false, true}) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            UUID needId = finishedJob(elder, helper);
            review(helperWrites ? helper : elder, helperWrites ? elder : helper, needId, 5);

            accountService.deleteOwnAccount(elder.getId());

            assertThat(users.existsById(elder.getId())).isFalse();
            assertThat(needs.existsById(needId)).isFalse();
            assertThat(users.existsById(helper.getId())).isTrue();
        }
    }

    @Test
    void familyWhoAreNoLongerLinkedCanBecomeFriends() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        FamilyLink link = familyLinks.save(FamilyLink.builder().elder(elder).familyUser(daughter).initiatedBy(elder)
                .relationship("Daughter").status(FamilyLinkStatus.ACTIVE).build());
        friendship(elder, daughter, ConnectionType.FAMILY, ConnectionStatus.ACTIVE, TrustLevel.DISCOVERED);
        assertThatThrownBy(() -> ask(daughter, elder)).hasMessageStartingWith("A connection already exists");
        familyService.revoke(elder.getId(), link.getId());

        ConnectionResponse asked = ask(daughter, elder);

        Connection after = connections.findById(asked.getId()).orElseThrow();
        assertThat(after.getType()).isEqualTo(ConnectionType.SOCIAL);
        assertThat(after.getStatus()).isEqualTo(ConnectionStatus.PENDING);
        assertThatThrownBy(() -> ask(elder, daughter)).hasMessageStartingWith("A connection already exists");
    }

    private User[] familyStandingBehindAHelper() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        User helper = member(UserRole.HELPER);
        link(elder, daughter);
        Connection shared = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.TRUSTED);
        shared.setSharedWithFamily(true);
        connections.save(shared);
        standings.materializeChat(daughter.getId(), shared.getId());
        return new User[]{daughter, helper};
    }

    private FamilyLink link(User elder, User family) {
        return familyLinks.save(FamilyLink.builder().elder(elder).familyUser(family).initiatedBy(elder)
                .relationship("Daughter").status(FamilyLinkStatus.ACTIVE).build());
    }

    @Test
    void aFriendRequestNeverClosesTheChatBetweenFamilyAndHelper() {
        User[] pair = familyStandingBehindAHelper();

        assertThatThrownBy(() -> ask(pair[1], pair[0])).hasMessageStartingWith("A connection already exists");
        assertThatThrownBy(() -> ask(pair[0], pair[1])).hasMessageStartingWith("A connection already exists");

        Connection chat = between(pair[0], pair[1]);
        assertThat(chat.getType()).isEqualTo(ConnectionType.FAMILY);
        assertThat(chat.getStatus()).isEqualTo(ConnectionStatus.ACTIVE);
    }

    @Test
    void familyLinkedAgainCanWriteStraightAwayEvenIfTheyBecameFriendsInBetween() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        friendship(elder, daughter, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.DISCOVERED);
        link(elder, daughter);

        UUID chat = standings.openFamilyMemberChat(daughter.getId(), elder.getId());

        com.towinly.messaging.dto.MessageRequest hello = new com.towinly.messaging.dto.MessageRequest();
        hello.setContent("Hello Mum");
        assertThat(messageService.send(chat, daughter.getId(), com.towinly.common.enums.MessageChannel.MAIN, hello)).isNotNull();
        assertThat(connections.findAllBetweenUsers(elder.getId(), daughter.getId())).hasSize(1);
    }

    @Test
    void aFriendshipThatAlreadyOpenedItsChatIsLeftAsItIs() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        Connection friends = friendship(elder, daughter, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.PHONE_CALL);
        link(elder, daughter);

        assertThat(standings.openFamilyMemberChat(daughter.getId(), elder.getId())).isEqualTo(friends.getId());
        assertThat(reload(friends).getType()).isEqualTo(ConnectionType.SOCIAL);
    }

    @Test
    void openingTheFamilyChatNeverEndsAPausedFriendship() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        Connection friends = friendship(elder, daughter, ConnectionType.SOCIAL, ConnectionStatus.PAUSED, TrustLevel.PHONE_CALL);
        friends.setBankedTrustLevel(TrustLevel.PHONE_CALL);
        connections.save(friends);
        link(elder, daughter);

        assertThat(standings.openFamilyMemberChat(daughter.getId(), elder.getId())).isEqualTo(friends.getId());

        assertThat(reload(friends)).satisfies(after -> {
            assertThat(after.getType()).isEqualTo(ConnectionType.SOCIAL);
            assertThat(after.getStatus()).isEqualTo(ConnectionStatus.PAUSED);
            assertThat(after.getCurrentTrustLevel()).isEqualTo(TrustLevel.PHONE_CALL);
            assertThat(after.getBankedTrustLevel()).isEqualTo(TrustLevel.PHONE_CALL);
        });
    }

    @Test
    void aNewFriendshipIsOpenToFamilyOnlyWhileTheyAreLinked() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        Connection friends = friendship(elder, daughter, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.DISCOVERED);
        FamilyLink link = link(elder, daughter);
        com.towinly.messaging.dto.MessageRequest hello = new com.towinly.messaging.dto.MessageRequest();
        hello.setContent("Hello Mum");

        assertThat(standings.openFamilyMemberChat(daughter.getId(), elder.getId())).isEqualTo(friends.getId());
        assertThat(reload(friends).getType()).isEqualTo(ConnectionType.SOCIAL);
        assertThat(openToFamily(daughter, friends)).isTrue();
        messageService.send(friends.getId(), daughter.getId(), com.towinly.common.enums.MessageChannel.MAIN, hello);

        familyService.revoke(elder.getId(), link.getId());

        assertThat(openToFamily(daughter, friends)).isFalse();
        assertThatThrownBy(() -> messageService.send(friends.getId(), daughter.getId(),
                com.towinly.common.enums.MessageChannel.MAIN, hello)).hasMessage("Trust level too low to message");
    }

    private boolean openToFamily(User viewer, Connection friends) {
        return connectionService.getMyConnections(viewer.getId(), ConnectionStatus.ACTIVE).stream()
                .filter(c -> c.getId().equals(friends.getId())).findFirst().orElseThrow().isOpenToFamily();
    }

    @Test
    void twoPeopleOpeningTheirFirstChatTogetherShareOne() throws Exception {
        for (int i = 0; i < 15; i++) {
            User elder = member(UserRole.ELDER);
            User daughter = member(UserRole.FAMILY);
            link(elder, daughter);

            Thread one = quietly(() -> standings.openFamilyMemberChat(daughter.getId(), elder.getId()));
            Thread two = quietly(() -> standings.openFamilyMemberChat(elder.getId(), daughter.getId()));
            one.join();
            two.join();

            assertThat(connections.findAllBetweenUsers(elder.getId(), daughter.getId())).hasSize(1);
        }
    }

    @Test
    void aReviewSentWhileThePersonLeavesNeverStopsThemLeaving() throws Exception {
        for (int i = 0; i < 15; i++) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            UUID job = finishedJob(elder, helper);

            Thread reviewing = quietly(() -> review(elder, helper, job, 5));
            Thread leaving = quietly(() -> accountService.deleteOwnAccount(helper.getId()));
            reviewing.join();
            leaving.join();

            assertThat(users.existsById(helper.getId())).isFalse();
            assertThat(users.existsById(elder.getId())).isTrue();
        }
    }

    @Test
    void aNumberFromAnotherCountryNeverBlocksACanadianOne() {
        User abroad = member(UserRole.ELDER);
        User montreal = member(UserRole.ELDER);
        String digits = "514555" + (1000 + new java.util.Random().nextInt(9000));
        sql.update("UPDATE users SET phone = NULL WHERE phone LIKE '%' || ?", digits);
        sql.update("UPDATE users SET phone = ? WHERE id = ?", "+" + digits, abroad.getId());

        profileService.updatePhone(montreal.getId(), "+1" + digits);

        assertThat(users.findById(montreal.getId()).orElseThrow().getPhone()).isEqualTo("+1" + digits);
    }

    @Test
    void twoFriendsLeavingAtTheSameMomentBothLeave() throws Exception {
        for (int i = 0; i < 15; i++) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            finishedJob(elder, helper);

            Thread one = quietly(() -> accountService.deleteOwnAccount(elder.getId()));
            Thread two = quietly(() -> accountService.deleteOwnAccount(helper.getId()));
            one.join();
            two.join();

            assertThat(users.existsById(elder.getId())).isFalse();
            assertThat(users.existsById(helper.getId())).isFalse();
        }
    }

    @Test
    void aPhotoThatArrivesDuringASaveIsKept() throws Exception {
        for (int i = 0; i < 15; i++) {
            User elder = member(UserRole.ELDER);
            com.towinly.profile.dto.ElderProfileRequest profile = new com.towinly.profile.dto.ElderProfileRequest();
            profile.setName("Rose");
            profile.setAge(74);
            profile.setLanguages(new String[]{"English"});
            profileService.createOrUpdateElderProfile(elder.getId(), profile);
            String fresh = "https://photos.example/" + UUID.randomUUID();

            profile.setBio("Draft " + i);
            Thread saving = quietly(() -> profileService.createOrUpdateElderProfile(elder.getId(), profile));
            Thread photo = quietly(() -> profileService.updatePhotoUrl(elder.getId(), fresh));
            saving.join();
            photo.join();

            assertThat(sql.queryForObject("SELECT photo_url FROM elder_profiles WHERE user_id = ?", String.class, elder.getId()))
                    .isEqualTo(fresh);
        }
    }

    @Test
    void aNumberSavedBeforeCountryCodesStillBelongsToItsOwner() {
        User first = member(UserRole.ELDER);
        User second = member(UserRole.ELDER);
        String bare = "647555" + (1000 + new java.util.Random().nextInt(9000));
        sql.update("UPDATE users SET phone = NULL WHERE phone LIKE '%' || ?", bare);
        sql.update("UPDATE users SET phone = ? WHERE id = ?", bare, first.getId());

        assertThatThrownBy(() -> profileService.updatePhone(second.getId(), "+1" + bare))
                .hasMessage("This phone number is already registered.");
        profileService.updatePhone(first.getId(), "+1" + bare);
        assertThat(users.findById(first.getId()).orElseThrow().getPhone()).isEqualTo("+1" + bare);
    }

    @Test
    void theTeamRemovingAFriendshipTakesThePointsAndTheReunionBack() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        finishedJob(elder, helper);
        scores.recalculate(helper.getId());
        assertThat(score(helper)).isPositive();
        var reunion = reunions.save(com.towinly.reunion.entity.Reunion.builder().elder(elder).organiser(helper)
                .organiserKind(com.towinly.common.enums.ReunionOrganiserKind.HELPER).institution("Class of 1968")
                .step(com.towinly.common.enums.ReunionStep.FINDING).build());

        adminService.deleteConnection(between(elder, helper).getId());

        assertThat(score(helper)).isZero();
        assertThat(reunions.findById(reunion.getId()).orElseThrow().getStep())
                .isEqualTo(com.towinly.common.enums.ReunionStep.ORGANISER);
    }

    @Test
    void theTeamRemovingAReviewTakesItsPointsBack() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        UUID needId = finishedJob(elder, helper);
        double before = refreshed(helper);
        UUID review = review(elder, helper, needId, 5);
        assertThat(refreshed(helper)).isGreaterThan(before);

        adminService.deleteReview(review);

        assertThat(score(helper)).isEqualTo(before);
    }

    @Test
    void aReviewOfADeletedRequestIsNotReplacedByALaterOne() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        UUID needId = finishedJob(elder, helper);
        review(elder, helper, needId, 5);
        adminService.deleteNeed(needId);

        review(elder, helper, null, 2);
        review(elder, helper, null, 3);

        assertThat(reviews.findByReviewerIdOrderByCreatedAtDesc(elder.getId()))
                .extracting(r -> r.getRating()).containsExactlyInAnyOrder(5, 3);
    }

    @Test
    void aHelperLeavingWhileBeingChosenNeverLeavesTheRequestWithNobody() throws Exception {
        for (int i = 0; i < 15; i++) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            UUID needId = need(elder);
            needService.apply(helper.getId(), needId, null);

            Thread choosing = quietly(() -> needService.acceptHelper(elder.getId(), needId, helper.getId()));
            Thread leaving = quietly(() -> accountService.deleteOwnAccount(helper.getId()));
            choosing.join();
            leaving.join();

            assertThat(users.existsById(helper.getId())).isFalse();
            assertThat(needs.findById(needId).orElseThrow().getStatus()).isEqualTo(NeedStatus.OPEN);
        }
    }

    @Test
    void onlyOpenChatsCountAsUnread() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        User daughter = member(UserRole.FAMILY);
        Connection open = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);
        Connection closed = friendship(elder, daughter, ConnectionType.FAMILY, ConnectionStatus.ACTIVE, TrustLevel.DISCOVERED);
        say(open, helper);
        say(closed, daughter);
        assertThat(messageService.unreadConversationCount(elder.getId())).isEqualTo(1);

        connectionService.endConnection(elder.getId(), open.getId());

        assertThat(messageService.unreadConversationCount(elder.getId())).isZero();
    }

    @Test
    void movingClearsTheNearbyListsPeopleAlreadyLoaded() {
        var nearby = caches.getCache("discovery-helpers");
        nearby.put("somebody", "an old list");

        profileService.updateLocation(member(UserRole.HELPER).getId(), null, null, "Toronto");

        assertThat(nearby.get("somebody")).isNull();
    }

    @Test
    void aVeryLongReunionPlanStillReachesTheFamily() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        familyLinks.save(FamilyLink.builder().elder(elder).familyUser(daughter).initiatedBy(elder)
                .relationship("Daughter").status(FamilyLinkStatus.ACTIVE).build());

        sosService.notifyReunionPlanned(elder.getId(), "d".repeat(300), "v".repeat(300));

        assertThat(familyAlerts.findAll()).filteredOn(a -> a.getElder().getId().equals(elder.getId()))
                .singleElement().satisfies(a -> assertThat(a.getBody()).hasSize(500).endsWith("\u2026"));
    }

    @Test
    void moreMistakesAreAnsweredPlainly() throws Exception {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection chat = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);
        String signedIn = "Bearer " + jwtUtil.generateToken(elder.getId().toString(), elder.getEmail(),
                elder.getRole().name(), elder.getTokenVersion(), true);

        expect(get("/api/messages/" + chat.getId() + "?sort=nope"), signedIn, 400);
        expect(get("/api/messages/" + chat.getId() + "?page=2147483647&size=2000"), signedIn, 400);
        expect(get("/api/connections?page=2147483647&size=2000"), signedIn, 200, 400);
        expect(get("/api/needs/open?sort=nope"), signedIn, 200, 400);
        for (String odd : List.of("id;drop", "id)", "createdAt desc", "(select 1)")) {
            expect(get("/api/needs/open").param("sort", odd), signedIn, 400);
        }
        expect(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/profile/photo"), signedIn, 400);
        mvc.perform(get("/api/discover/helpers?radiusKm=abc").header("Authorization", signedIn))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", startsWith("We couldn't read that request")));
        String offer = "/api/needs/" + need(elder) + "/apply";
        mvc.perform(post(offer).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"" + "x".repeat(2001) + "\"}")
                .header("Authorization", signedIn)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", startsWith("Please use 2000 characters or fewer")));
        User other = member(UserRole.HELPER);
        expect(post("/api/connections/request").contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetUserId\":\"" + other.getId() + "\",\"type\":null}"), signedIn, 200, 201);
    }

    @Test
    void aNewPasswordKeepsThisDeviceLoggedInAndEndsTheOthers() throws Exception {
        User elder = member(UserRole.ELDER);
        elder.setPasswordHash(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode("old garden gate"));
        users.save(elder);
        String before = "Bearer " + jwtUtil.generateToken(elder.getId().toString(), elder.getEmail(),
                elder.getRole().name(), elder.getTokenVersion(), true);

        String answer = mvc.perform(post("/api/auth/change-password").header("Authorization", before)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"old garden gate\",\"newPassword\":\"slow tortoise walks 41\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        String after = "Bearer " + new com.fasterxml.jackson.databind.ObjectMapper().readTree(answer).get("token").asText();
        expect(get("/api/connections"), after, 200);
        expect(get("/api/connections"), before, 401);
    }

    @Test
    void guessingTheCurrentPasswordIsStoppedAfterAFewTries() throws Exception {
        User elder = member(UserRole.ELDER);
        elder.setPasswordHash(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode("old garden gate"));
        users.save(elder);
        String signedIn = "Bearer " + jwtUtil.generateToken(elder.getId().toString(), elder.getEmail(),
                elder.getRole().name(), elder.getTokenVersion(), true);

        for (int i = 0; i < 5; i++) {
            changePassword(signedIn, "wrong guess " + i).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message", startsWith("Current password is incorrect")));
        }
        changePassword(signedIn, "old garden gate").andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.message", startsWith("Too many")));
        assertThat(users.findById(elder.getId()).orElseThrow().getTokenVersion()).isEqualTo(elder.getTokenVersion());
    }

    @Test
    void guessesSentTogetherStillStopAtTheLimit() throws Exception {
        User elder = withPassword("old garden gate");
        java.util.concurrent.atomic.AtomicInteger judged = new java.util.concurrent.atomic.AtomicInteger();
        List<Thread> guesses = new java.util.ArrayList<>();
        for (int i = 0; i < 25; i++) {
            String guess = "wrong guess " + i;
            guesses.add(quietly(() -> {
                try {
                    authService.changePassword(elder.getId(), passwords(guess, "slow tortoise walks 41"));
                } catch (IllegalArgumentException refused) {
                    if (refused.getMessage().startsWith("Current password is incorrect")) judged.incrementAndGet();
                } catch (com.towinly.common.exception.RateLimitException stopped) {
                    return;
                }
            }));
        }
        for (Thread guess : guesses) guess.join();

        assertThat(judged.get()).isEqualTo(5);
    }

    @Test
    void onlyOneOfSeveralPasswordChangesSentTogetherWins() throws Exception {
        User elder = withPassword("old garden gate");
        java.util.concurrent.atomic.AtomicInteger changed = new java.util.concurrent.atomic.AtomicInteger();
        List<Thread> changes = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String next = "slow tortoise walks 4" + i;
            changes.add(quietly(() -> {
                authService.changePassword(elder.getId(), passwords("old garden gate", next));
                changed.incrementAndGet();
            }));
        }
        for (Thread change : changes) change.join();

        assertThat(changed.get()).isEqualTo(1);
    }

    @Test
    void aResetByEmailOpensALockedPasswordChangeAgain() throws Exception {
        User elder = withPassword("old garden gate");
        for (int i = 0; i < 5; i++) {
            String guess = "wrong guess " + i;
            assertThatThrownBy(() -> authService.changePassword(elder.getId(), passwords(guess, "slow tortoise walks 41")))
                    .hasMessageStartingWith("Current password is incorrect");
        }
        User locked = users.findById(elder.getId()).orElseThrow();
        String link = UUID.randomUUID().toString();
        locked.setPasswordResetToken(link);
        locked.setPasswordResetExpiresAt(java.time.LocalDateTime.now().plusMinutes(30));
        users.save(locked);

        authService.resetPassword(link, "new garden gate 7");

        assertThat(authService.changePassword(elder.getId(), passwords("new garden gate 7", "slow tortoise walks 41"))).isNotNull();
    }

    private User withPassword(String password) {
        User elder = member(UserRole.ELDER);
        elder.setPasswordHash(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode(password));
        return users.save(elder);
    }

    private static com.towinly.auth.dto.ChangePasswordRequest passwords(String current, String next) {
        com.towinly.auth.dto.ChangePasswordRequest request = new com.towinly.auth.dto.ChangePasswordRequest();
        request.setCurrentPassword(current);
        request.setNewPassword(next);
        return request;
    }

    private org.springframework.test.web.servlet.ResultActions changePassword(String signedIn, String current) throws Exception {
        return mvc.perform(post("/api/auth/change-password").header("Authorization", signedIn)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"slow tortoise walks 41\"}"));
    }

    @Test
    void aHelpersNewDateOfBirthIsTheOneTheySeeAgain() {
        User helper = member(UserRole.HELPER);
        profileService.createOrUpdateHelperProfile(helper.getId(), helperForm(java.time.LocalDate.of(1998, 3, 4)));
        profileService.createOrUpdateHelperProfile(helper.getId(), helperForm(java.time.LocalDate.of(1999, 5, 6)));
        assertThat(profileService.getProfile(helper.getId()).getDateOfBirth()).isEqualTo("1999-05-06");

        profileService.createOrUpdateHelperProfile(helper.getId(), helperForm(null));
        assertThat(profileService.getProfile(helper.getId()).getDateOfBirth()).isEqualTo("1999-05-06");
    }

    @Test
    void aFamilyMemberKeepsOneProfileAndTheirPhotoWhicheverWayTheySaveIt() {
        User daughter = member(UserRole.FAMILY);
        com.towinly.profile.dto.ElderProfileRequest oldApp = new com.towinly.profile.dto.ElderProfileRequest();
        oldApp.setName("Nina Old");
        oldApp.setAge(41);
        profileService.createOrUpdateElderProfile(daughter.getId(), oldApp);
        profileService.updatePhotoUrl(daughter.getId(), "https://pictures/one.jpg");

        profileService.createOrUpdateHelperProfile(daughter.getId(), helperForm(null));
        assertThat(profileRows(daughter)).isEqualTo("0 elder, 1 helper, https://pictures/one.jpg");

        profileService.updatePhotoUrl(daughter.getId(), "https://pictures/two.jpg");
        profileService.createOrUpdateElderProfile(daughter.getId(), oldApp);
        assertThat(profileRows(daughter)).isEqualTo("1 elder, 0 helper, https://pictures/two.jpg");
        assertThat(profileService.getProfile(daughter.getId()).getName()).isEqualTo("Nina Old");
    }

    private static com.towinly.profile.dto.HelperProfileRequest helperForm(java.time.LocalDate born) {
        com.towinly.profile.dto.HelperProfileRequest form = new com.towinly.profile.dto.HelperProfileRequest();
        form.setName("Nina New");
        form.setAge(41);
        form.setDateOfBirth(born);
        return form;
    }

    private String profileRows(User person) {
        return sql.queryForObject("""
                SELECT (SELECT count(*) FROM elder_profiles WHERE user_id = :me) || ' elder, '
                    || (SELECT count(*) FROM helper_profiles WHERE user_id = :me) || ' helper, '
                    || coalesce((SELECT photo_url FROM elder_profiles WHERE user_id = :me),
                                (SELECT photo_url FROM helper_profiles WHERE user_id = :me))
                """.replace(":me", "'" + person.getId() + "'"), String.class);
    }

    private static Thread quietly(Runnable work) {
        Thread thread = new Thread(() -> {
            try {
                work.run();
            } catch (RuntimeException refused) {
                assertThat(refused).isInstanceOfAny(IllegalArgumentException.class, IllegalStateException.class);
            }
        });
        thread.start();
        return thread;
    }

    private void say(Connection chat, User from) {
        messages.save(com.towinly.messaging.entity.Message.builder().connection(chat).sender(from).content("Hello").build());
    }

    private UUID finishedJob(User elder, User helper) {
        UUID needId = need(elder);
        needService.apply(helper.getId(), needId, null);
        needService.acceptHelper(elder.getId(), needId, helper.getId());
        needService.complete(elder.getId(), needId);
        Connection friends = between(elder, helper);
        friends.setCurrentTrustLevel(TrustLevel.TRUSTED);
        friends.setBankedTrustLevel(TrustLevel.TRUSTED);
        connections.save(friends);
        return needId;
    }

    private UUID review(User from, User about, UUID needId, int rating) {
        ReviewRequest request = new ReviewRequest();
        request.setRevieweeId(about.getId());
        request.setNeedId(needId);
        request.setRating(rating);
        return reviewService.submitReview(from.getId(), request).getId();
    }

    private double refreshed(User user) {
        scores.recalculate(user.getId());
        return score(user);
    }

    private double score(User user) {
        return users.findById(user.getId()).orElseThrow().getTrustScore();
    }

    @Test
    void openingTheFamilyChatLeavesAWaitingFriendRequestWaiting() {
        for (boolean elderOpens : new boolean[]{true, false}) {
            User elder = member(UserRole.ELDER);
            User daughter = member(UserRole.FAMILY);
            Connection asked = friendship(elder, daughter, ConnectionType.SOCIAL, ConnectionStatus.PENDING, TrustLevel.DISCOVERED);
            FamilyLink link = link(elder, daughter);

            UUID chat = elderOpens ? standings.openFamilyMemberChat(elder.getId(), daughter.getId())
                    : standings.openFamilyMemberChat(daughter.getId(), elder.getId());
            familyService.revoke(elder.getId(), link.getId());

            assertThat(chat).isNotEqualTo(asked.getId());
            assertThat(connections.findById(chat).orElseThrow().getType()).isEqualTo(ConnectionType.FAMILY);
            assertThat(reload(asked).getStatus()).isEqualTo(ConnectionStatus.PENDING);
            assertThat(reload(asked).getType()).isEqualTo(ConnectionType.SOCIAL);
        }
    }

    @Test
    void askingSomeoneWhoIsLeavingIsAnsweredPlainly() throws Exception {
        for (int i = 0; i < 25; i++) {
            User asker = member(UserRole.ELDER);
            User leaver = member(UserRole.HELPER);
            java.util.concurrent.atomic.AtomicReference<Exception> refused = new java.util.concurrent.atomic.AtomicReference<>();

            Thread asking = new Thread(() -> {
                try {
                    ask(asker, leaver);
                } catch (Exception e) {
                    refused.set(e);
                }
            });
            asking.start();
            Thread leaving = quietly(() -> accountService.deleteOwnAccount(leaver.getId()));
            asking.join();
            leaving.join();

            assertThat(users.existsById(leaver.getId())).isFalse();
            if (refused.get() != null) assertThat(refused.get()).hasMessageStartingWith("User not found");
        }
    }

    @Test
    void aPhotoRemovedByAnAdminStaysRemovedWhateverTheMemberSaves() throws Exception {
        for (int i = 0; i < 15; i++) {
            User elder = member(UserRole.ELDER);
            com.towinly.profile.dto.ElderProfileRequest profile = new com.towinly.profile.dto.ElderProfileRequest();
            profile.setName("Rose");
            profile.setAge(74);
            profile.setLanguages(new String[]{"English"});
            profileService.createOrUpdateElderProfile(elder.getId(), profile);
            profileService.updatePhotoUrl(elder.getId(), "https://photos.example/" + UUID.randomUUID());

            profile.setBio("Draft " + i);
            Thread saving = quietly(() -> profileService.createOrUpdateElderProfile(elder.getId(), profile));
            Thread removing = quietly(() -> adminService.deleteUserPhoto(elder.getId()));
            saving.join();
            removing.join();

            assertThat(sql.queryForObject("SELECT photo_url FROM elder_profiles WHERE user_id = ?", String.class, elder.getId())).isNull();
        }
    }

    @Test
    void everyFriendIsOnExactlyOnePage_evenWithSomebodyBlocked() {
        User elder = member(UserRole.ELDER);
        java.util.Set<UUID> expected = new java.util.HashSet<>();
        for (int i = 0; i < 5; i++) {
            User helper = member(UserRole.HELPER);
            Connection friends = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);
            if (i == 2) blocks.block(elder.getId(), helper.getId());
            else expected.add(friends.getId());
        }

        List<UUID> seen = new java.util.ArrayList<>();
        for (int page = 0; page < 4; page++) {
            connectionService.getMyConnections(elder.getId(), null, org.springframework.data.domain.PageRequest.of(page, 2))
                    .forEach(c -> seen.add(c.getId()));
        }
        assertThat(seen).hasSize(4).containsExactlyInAnyOrderElementsOf(expected);
    }
}
