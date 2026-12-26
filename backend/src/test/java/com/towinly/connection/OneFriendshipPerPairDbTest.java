package com.towinly.connection;

import com.towinly.common.DbPeople;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.service.TrustScoreService;
import com.towinly.connection.entity.Connection;
import com.towinly.family.entity.FamilyLink;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Two people have at most one friendship that lasts, whichever rows are stored for them:
 *
 * <pre>
 * stored rows                          what happens              what comes out
 * request waits + open family chat     yes, still linked         the chat's row, now the friendship, still open to family
 * request waits + closed family chat   yes                       the chat's row, now the friendship asked for
 * request waits + family/helper chat   yes                       the chat's row, now an ordinary chat
 * request waits + a friendship         yes                       the friendship as it was
 * request waits + any chat             no                        the chat as it was
 * request waits + (closed) chat        an offer is accepted      the chat's row, a new friendship, nothing waits
 * closed family chat                   ask again, yes            the chat's row, a new friendship
 * two open rows from before            any of these, or the end  one row with every message, or none
 * </pre>
 */
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class OneFriendshipPerPairDbTest extends DbPeople {

    @Autowired TrustScoreService scores;

    private record Case(User elder, User kin, FamilyLink link, UUID request, UUID chat, boolean elderAsked, String name) {
        User asked() { return elderAsked ? kin : elder; }
    }

    /** Somebody asked to be friends, then the two were linked as family and wrote in the family chat. */
    private List<Case> requestsBesideAFamilyChat() {
        List<Case> cases = new java.util.ArrayList<>();
        for (UserRole role : List.of(UserRole.FAMILY, UserRole.HELPER)) {
            for (boolean elderAsks : new boolean[]{true, false}) {
                for (boolean elderOpens : new boolean[]{true, false}) {
                    User elder = member(UserRole.ELDER);
                    User kin = member(role);
                    UUID request = (elderAsks ? ask(elder, kin, "Shall we be friends?") : ask(kin, elder, "Shall we be friends?")).getId();
                    FamilyLink link = link(elder, kin);
                    UUID chat = elderOpens ? standings.openFamilyMemberChat(elder.getId(), kin.getId())
                            : standings.openFamilyMemberChat(kin.getId(), elder.getId());
                    say(chat, elder, MAIN, "one");
                    say(chat, kin, MAIN, "two");
                    cases.add(new Case(elder, kin, link, request, chat, elderAsks,
                            role + ", " + (elderAsks ? "elder" : "kin") + " asked, " + (elderOpens ? "elder" : "kin") + " opened"));
                }
            }
        }
        return cases;
    }

    @Test
    void aYesWhileLinkedMakesTheFamilyChatTheirFriendship() {
        for (Case c : requestsBesideAFamilyChat()) {
            UUID answered = answer(c.asked(), c.request(), true).getId();

            Connection friends = theOnlyFriendship(c.elder(), c.kin(), c.name());
            assertThat(friends.getId()).as(c.name()).isEqualTo(c.chat()).isEqualTo(answered);
            assertThat(friends.getType()).as(c.name()).isEqualTo(ConnectionType.SOCIAL);
            say(answered, c.kin(), MAIN, "three");
            assertThat(wordsIn(answered)).as(c.name()).containsExactly("one", "two", "three");
            assertThat(standings.openFamilyMemberChat(c.kin().getId(), c.elder().getId())).as(c.name()).isEqualTo(answered);
        }
    }

    @Test
    void aYesAfterTheLinkEndedMakesTheClosedChatTheirFriendship() {
        for (Case c : requestsBesideAFamilyChat()) {
            familyService.revoke(c.elder().getId(), c.link().getId());

            UUID answered = answer(c.asked(), c.request(), true).getId();

            Connection friends = theOnlyFriendship(c.elder(), c.kin(), c.name());
            assertThat(friends.getId()).as(c.name()).isEqualTo(c.chat()).isEqualTo(answered);
            assertThat(friends.getType()).as(c.name()).isEqualTo(ConnectionType.SOCIAL);
            assertThat(friends.getCurrentTrustLevel()).as(c.name()).isEqualTo(TrustLevel.DISCOVERED);
            assertThat(friends.getSharedWithFamily()).as(c.name()).isFalse();
            assertThat(friends.getRequestMessage()).as(c.name()).isEqualTo("Shall we be friends?");
            assertThat(wordsIn(answered)).as(c.name()).containsExactly("one", "two");
            climbTo(TrustLevel.MESSAGING, c.elder(), c.kin(), answered);
            say(answered, c.elder(), MAIN, "three");

            connectionService.endConnection(c.kin().getId(), answered);

            nothingOpen(c.elder(), c.kin(), c.chat(), c.request());
        }
    }

    @Test
    void aNoLeavesTheFamilyChatAlone() {
        for (Case c : requestsBesideAFamilyChat()) {
            answer(c.asked(), c.request(), false);

            assertThat(theOnlyFriendship(c.elder(), c.kin(), c.name()).getId()).as(c.name()).isEqualTo(c.chat());
            assertThat(row(c.request()).getStatus()).as(c.name()).isEqualTo(ConnectionStatus.DECLINED);
            assertThat(wordsIn(c.chat())).as(c.name()).containsExactly("one", "two");
        }
    }

    @Test
    void anAcceptedOfferAfterTheLinkEndedStartsOneFriendshipAndNothingGoesOnWaiting() {
        for (Case c : requestsBesideAFamilyChat()) {
            if (c.kin().getRole() != UserRole.HELPER) continue;
            familyService.revoke(c.elder().getId(), c.link().getId());

            choose(c.elder(), c.kin());

            Connection friends = theOnlyFriendship(c.elder(), c.kin(), c.name());
            assertThat(friends.getId()).as(c.name()).isEqualTo(c.chat());
            assertThat(friends.getType()).as(c.name()).isEqualTo(ConnectionType.SERVICE);
            assertThat(friends.getSharedWithFamily()).as(c.name()).isFalse();
            assertThat(friends.getRequestMessage()).as(c.name()).isNull();
            assertThat(wordsIn(friends.getId())).as(c.name()).containsExactly("one", "two");
            assertThatThrownBy(() -> answer(c.asked(), c.request(), true)).hasMessage("Connection is not pending");
        }
    }

    @Test
    void anAcceptedOfferWhileLinkedKeepsTheOpenFamilyChat() {
        for (Case c : requestsBesideAFamilyChat()) {
            if (c.kin().getRole() != UserRole.HELPER) continue;

            choose(c.elder(), c.kin());

            Connection friends = theOnlyFriendship(c.elder(), c.kin(), c.name());
            assertThat(friends.getId()).as(c.name()).isEqualTo(c.chat());
            assertThat(friends.getType()).as(c.name()).isEqualTo(ConnectionType.FAMILY);
        }
    }

    @Test
    void aYesBetweenFamilyAndHelperKeepsTheirOneChat() {
        for (boolean helperAsks : new boolean[]{true, false}) {
            User elder = member(UserRole.ELDER);
            User daughter = member(UserRole.FAMILY);
            User helper = member(UserRole.HELPER);
            link(elder, daughter);
            UUID request = (helperAsks ? ask(helper, daughter) : ask(daughter, helper)).getId();
            Connection shared = sharedFriendship(elder, helper, TrustLevel.TRUSTED);
            UUID chat = standings.materializeChat(daughter.getId(), shared.getId());
            assertThat(chat).isNotEqualTo(request);
            say(chat, daughter, MAIN, "How was Mum today?");
            say(chat, helper, MAIN, "Very well.");

            UUID answered = answer(helperAsks ? daughter : helper, request, true).getId();

            Connection friends = theOnlyFriendship(daughter, helper, "helper asks " + helperAsks);
            assertThat(friends.getId()).isEqualTo(chat).isEqualTo(answered);
            assertThat(friends.getType()).isEqualTo(ConnectionType.PEER);
            connectionService.setFamilyVisibility(elder.getId(), shared.getId(), false);
            say(answered, helper, MAIN, "Still here.");
            assertThat(wordsIn(answered)).hasSize(3);

            connectionService.endConnection(daughter.getId(), answered);
            nothingOpen(daughter, helper, chat, request);
        }
    }

    @Test
    void askingAgainAfterTheLinkEndedKeepsTheClosedChatShutUntilTheYes() {
        for (boolean elderAsks : new boolean[]{true, false}) {
            User elder = member(UserRole.ELDER);
            User kin = member(UserRole.HELPER);
            FamilyLink link = link(elder, kin);
            UUID chat = standings.openFamilyMemberChat(kin.getId(), elder.getId());
            say(chat, kin, MAIN, "one");
            familyService.revoke(elder.getId(), link.getId());

            UUID refused = (elderAsks ? ask(elder, kin) : ask(kin, elder)).getId();
            assertThat(refused).isNotEqualTo(chat);
            nobodyCanWrite(elder, kin, chat, refused);
            answer(elderAsks ? kin : elder, refused, false);
            nobodyCanWrite(elder, kin, chat, refused);
        }
    }

    @Test
    void aYesAfterTheLinkEndedMakesOneFriendshipWhoeverAsks() {
        for (boolean elderAsks : new boolean[]{true, false}) {
            User elder = member(UserRole.ELDER);
            User kin = member(UserRole.HELPER);
            FamilyLink link = link(elder, kin);
            say(standings.openFamilyMemberChat(kin.getId(), elder.getId()), kin, MAIN, "one");
            familyService.revoke(elder.getId(), link.getId());

            answer(elderAsks ? kin : elder, (elderAsks ? ask(elder, kin) : ask(kin, elder)).getId(), true);

            Connection friends = theOnlyFriendship(elder, kin, "elder asks " + elderAsks);
            assertThat(friends.getType()).isNotEqualTo(ConnectionType.FAMILY);
            assertThat(wordsIn(friends.getId())).containsExactly("one");
        }
    }

    @Test
    void aFriendshipStaysAsItIsWhenAnOldRequestIsAnsweredToo() {
        for (ConnectionStatus status : List.of(ConnectionStatus.ACTIVE, ConnectionStatus.PAUSED)) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            Connection friends = friendship(elder, helper, ConnectionType.SERVICE, status, TrustLevel.VIDEO_CALL);
            friends.setSharedWithFamily(true);
            friends.setBankedTrustLevel(TrustLevel.PHONE_CALL);
            connections.save(friends);
            Connection waiting = friendship(helper, elder, ConnectionType.SOCIAL, ConnectionStatus.PENDING, TrustLevel.DISCOVERED);

            answer(elder, waiting.getId(), true);

            assertThat(theOnlyFriendship(elder, helper, status.name())).satisfies(kept -> {
                assertThat(kept.getId()).isEqualTo(friends.getId());
                assertThat(kept.getStatus()).isEqualTo(ConnectionStatus.ACTIVE);
                assertThat(kept.getCurrentTrustLevel()).isEqualTo(TrustLevel.VIDEO_CALL);
                assertThat(kept.getBankedTrustLevel()).isEqualTo(TrustLevel.PHONE_CALL);
                assertThat(kept.getSharedWithFamily()).isTrue();
            });
        }
    }

    @Test
    void twoOpenRowsFromBeforeBecomeOneAsSoonAsAnythingHappens() {
        for (String action : List.of("offer", "open the family chat", "finish a job", "end one", "end the other")) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            Connection strong = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.VIDEO_CALL);
            Connection weak = friendship(helper, elder, ConnectionType.SERVICE, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);
            strong.setBankedTrustLevel(TrustLevel.VIDEO_CALL);
            weak.setBankedTrustLevel(TrustLevel.MESSAGING);
            connections.save(strong);
            connections.save(weak);
            leaveMessage(strong, elder, "one");
            leaveMessage(weak, helper, "two");

            assertThat(connectionService.getMyConnections(elder.getId(), null)).hasSize(2);
            assertThatThrownBy(() -> ask(elder, helper)).hasMessageStartingWith("A connection already exists");
            switch (action) {
                case "offer" -> choose(elder, helper);
                case "open the family chat" -> {
                    link(elder, helper);
                    assertThat(standings.openFamilyMemberChat(helper.getId(), elder.getId())).isEqualTo(strong.getId());
                }
                case "finish a job" -> {
                    var job = stored(elder, NeedStatus.ASSIGNED);
                    offer(job, helper, com.towinly.common.enums.ApplicationStatus.ACCEPTED);
                    needService.complete(elder.getId(), job.getId());
                }
                case "end one" -> connectionService.endConnection(elder.getId(), strong.getId());
                default -> connectionService.endConnection(elder.getId(), weak.getId());
            }

            if (action.startsWith("end")) {
                nothingOpen(elder, helper, strong.getId(), weak.getId());
                continue;
            }
            Connection friends = theOnlyFriendship(elder, helper, action);
            assertThat(friends.getId()).as(action).isEqualTo(strong.getId());
            assertThat(friends.getCurrentTrustLevel()).as(action).isEqualTo(TrustLevel.VIDEO_CALL);
            assertThat(wordsIn(strong.getId())).as(action).containsExactly("one", "two");
        }
    }

    @Test
    void aFriendshipStoredTwiceIsCountedOnceAfterTheNextFinishedJob() {
        User elder = member(UserRole.ELDER);
        User once = member(UserRole.HELPER);
        User twice = member(UserRole.HELPER);
        friendship(elder, once, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.TRUSTED);
        friendship(elder, twice, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.TRUSTED);
        Connection doubled = friendship(twice, elder, ConnectionType.SERVICE, ConnectionStatus.ACTIVE, TrustLevel.TRUSTED);
        doubled.setBankedTrustLevel(TrustLevel.TRUSTED);
        connections.save(doubled);

        for (User helper : List.of(once, twice)) {
            var job = stored(elder, NeedStatus.ASSIGNED);
            offer(job, helper, com.towinly.common.enums.ApplicationStatus.ACCEPTED);
            needService.complete(elder.getId(), job.getId());
        }

        assertThat(score(once)).isPositive();
        assertThat(score(twice)).isEqualTo(score(once));
    }

    @Test
    void sayingYesWhileTheFamilyChatIsBeingOpenedStillLeavesOneChat() {
        for (int i = 0; i < 12; i++) {
            User elder = member(UserRole.ELDER);
            User kin = member(UserRole.FAMILY);
            UUID request = ask(kin, elder).getId();
            link(elder, kin);

            Throwable[] ended = together(() -> answer(elder, request, true),
                    () -> standings.openFamilyMemberChat(kin.getId(), elder.getId()));

            assertThat(ended).containsOnlyNulls();
            theOnlyFriendship(elder, kin, "round " + i);
        }
    }

    @Test
    void sayingYesWhileTheirOfferIsAcceptedStillLeavesOneFriendship() {
        for (int i = 0; i < 12; i++) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            FamilyLink link = link(elder, helper);
            UUID request = friendship(helper, elder, ConnectionType.SOCIAL, ConnectionStatus.PENDING, TrustLevel.DISCOVERED).getId();
            UUID chat = standings.openFamilyMemberChat(elder.getId(), helper.getId());
            say(chat, elder, MAIN, "one");
            familyService.revoke(elder.getId(), link.getId());
            UUID needId = post(elder);
            needService.apply(helper.getId(), needId, null);

            together(() -> answer(elder, request, true), () -> needService.acceptHelper(elder.getId(), needId, helper.getId()));

            assertThat(needs.findById(needId).orElseThrow().getStatus()).isEqualTo(NeedStatus.ASSIGNED);
            assertThat(wordsIn(theOnlyFriendship(elder, helper, "round " + i).getId())).containsExactly("one");
        }
    }

    @Test
    void familyOpeningTheHelpersChatTwiceAtOnceSharesOne() {
        for (int i = 0; i < 12; i++) {
            User elder = member(UserRole.ELDER);
            User daughter = member(UserRole.FAMILY);
            User helper = member(UserRole.HELPER);
            link(elder, daughter);
            UUID shared = sharedFriendship(elder, helper, TrustLevel.MESSAGING).getId();

            Throwable[] ended = together(() -> standings.materializeChat(daughter.getId(), shared),
                    () -> standings.materializeChat(daughter.getId(), shared));

            assertThat(ended).containsOnlyNulls();
            assertThat(connections.findAllBetweenUsers(daughter.getId(), helper.getId())).hasSize(1);
        }
    }

    @Test
    void familyOpeningTheHelpersChatWaitsForTheHelpersOwnRequest() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        User helper = member(UserRole.HELPER);
        link(elder, daughter);
        UUID shared = sharedFriendship(elder, helper, TrustLevel.MESSAGING).getId();

        Throwable refused = overlapping(() -> standings.materializeChat(daughter.getId(), shared), () -> ask(helper, daughter));

        assertThat(refused).hasMessageStartingWith("A connection already exists");
        assertThat(theOnlyFriendship(daughter, helper, "").getType()).isEqualTo(ConnectionType.FAMILY);
    }

    @Test
    void aFriendRequestWaitsForSomebodyWhoIsLeaving() {
        User leaver = member(UserRole.HELPER);
        User asker = member(UserRole.ELDER);

        assertThat(overlapping(() -> accountService.deleteOwnAccount(leaver.getId()), () -> ask(asker, leaver)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("User not found");
        assertThat(users.existsById(leaver.getId())).isFalse();
    }

    @Test
    void openingAFamilyChatWaitsForWhoeverIsLeaving() {
        for (boolean theOpenerLeaves : new boolean[]{false, true}) {
            User elder = member(UserRole.ELDER);
            User daughter = member(UserRole.FAMILY);
            link(elder, daughter);
            User leaver = theOpenerLeaves ? daughter : elder;

            assertThat(overlapping(() -> accountService.deleteOwnAccount(leaver.getId()),
                    () -> standings.openFamilyMemberChat(daughter.getId(), elder.getId())))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("User not found");
            assertThat(users.existsById(leaver.getId())).isFalse();
        }
    }

    @Test
    void openingTheChatWithAHelperWaitsForWhoeverIsLeaving() {
        for (String who : List.of("helper", "daughter", "elder")) {
            User elder = member(UserRole.ELDER);
            User daughter = member(UserRole.FAMILY);
            User helper = member(UserRole.HELPER);
            link(elder, daughter);
            UUID shared = sharedFriendship(elder, helper, TrustLevel.MESSAGING).getId();
            User leaver = who.equals("helper") ? helper : who.equals("daughter") ? daughter : elder;

            assertThat(overlapping(() -> accountService.deleteOwnAccount(leaver.getId()),
                    () -> standings.materializeChat(daughter.getId(), shared)))
                    .as(who).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("User not found");
            assertThat(users.existsById(leaver.getId())).isFalse();
        }
    }

    @Test
    void aFriendshipThatStartsAgainIsPrivateAndForgetsTheOldRequest() {
        for (String restart : List.of("ask", "offer")) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            Connection old = friendship(helper, elder, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.TRUSTED);
            old.setSharedWithFamily(true);
            old.setRequestMessage("Hello from the first time");
            connections.save(old);
            connectionService.endConnection(elder.getId(), old.getId());

            if (restart.equals("ask")) answer(elder, ask(helper, elder).getId(), true);
            else choose(elder, helper);

            Connection again = theOnlyFriendship(elder, helper, restart);
            assertThat(again.getSharedWithFamily()).as(restart).isFalse();
            assertThat(again.getRequestMessage()).as(restart).isNull();
        }
    }

    @Test
    void endingAFriendshipIsNeverUndoneBySharingItAtTheSameMoment() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection friends = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);

        Throwable refused = overlapping(() -> connectionService.endConnection(helper.getId(), friends.getId()),
                () -> connectionService.setFamilyVisibility(elder.getId(), friends.getId(), true));

        assertThat(refused).hasMessage("Only active connections can be shared with family");
        assertThat(reload(friends).getStatus()).isEqualTo(ConnectionStatus.ENDED);
    }

    @Test
    void aTrustStepConfirmedWhileTheFriendshipIsSharedIsKept() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection friends = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);
        trustService.confirmTrustLevel(elder.getId(), friends.getId(), null);

        Throwable refused = overlapping(() -> trustService.confirmTrustLevel(helper.getId(), friends.getId(), null),
                () -> connectionService.setFamilyVisibility(elder.getId(), friends.getId(), true));

        assertThat(refused).isNull();
        assertThat(reload(friends).getCurrentTrustLevel()).isEqualTo(TrustLevel.PHONE_CALL);
        assertThat(reload(friends).getSharedWithFamily()).isTrue();
    }

    @Test
    void aTrustStepReachedWhileAJobIsFinishedIsKeptAndCounted() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        UUID needId = choose(elder, helper);
        Connection friends = theOnlyFriendship(elder, helper, "");
        trustService.confirmTrustLevel(elder.getId(), friends.getId(), null);

        Throwable refused = overlapping(() -> trustService.confirmTrustLevel(helper.getId(), friends.getId(), null),
                () -> needService.complete(elder.getId(), needId));

        assertThat(refused).isNull();
        assertThat(reload(friends).getCurrentTrustLevel()).isEqualTo(TrustLevel.MESSAGING);
        assertThat(reload(friends).getBankedTrustLevel()).isEqualTo(TrustLevel.MESSAGING);
    }

    private Connection theOnlyFriendship(User a, User b, String what) {
        List<Connection> rows = connections.findAllBetweenUsers(a.getId(), b.getId());
        assertThat(rows).as(what + ": nothing waits").noneMatch(c -> c.getStatus() == ConnectionStatus.PENDING);
        List<Connection> open = rows.stream()
                .filter(c -> c.getStatus() == ConnectionStatus.ACTIVE || c.getStatus() == ConnectionStatus.PAUSED).toList();
        assertThat(open).as(what + ": one friendship").hasSize(1);
        assertThat(connectionService.getMyConnections(a.getId(), ConnectionStatus.ACTIVE)).as(what).hasSize(1);
        return open.get(0);
    }

    private void nothingOpen(User a, User b, UUID... chats) {
        assertThat(connections.findAllBetweenUsers(a.getId(), b.getId()))
                .noneMatch(c -> c.getStatus() == ConnectionStatus.ACTIVE || c.getStatus() == ConnectionStatus.PAUSED);
        nobodyCanWrite(a, b, chats);
    }

    private void nobodyCanWrite(User a, User b, UUID... chats) {
        for (UUID chat : chats) {
            assertThatThrownBy(() -> say(chat, a, MAIN, "Are you there?")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> say(chat, b, MAIN, "Are you there?")).isInstanceOf(IllegalStateException.class);
        }
    }

    private void climbTo(TrustLevel goal, User elder, User other, UUID chat) {
        while (row(chat).getCurrentTrustLevel() != goal) {
            trustService.confirmTrustLevel(elder.getId(), chat, null);
            trustService.confirmTrustLevel(other.getId(), chat, null);
        }
    }

    private double score(User user) {
        scores.recalculate(user.getId());
        return users.findById(user.getId()).orElseThrow().getTrustScore();
    }
}
