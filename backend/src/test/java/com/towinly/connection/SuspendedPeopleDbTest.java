package com.towinly.connection;

import com.towinly.common.DbPeople;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.DelegatedPower;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.family.dto.FamilyRequest;
import com.towinly.passon.service.KeyholderService;
import com.towinly.trust.dto.TrustActionRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static com.towinly.block.service.BlockService.NOT_AVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Who can still become a friend, family or a keyholder once something has ended or stopped. */
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class SuspendedPeopleDbTest extends DbPeople {

    @Autowired KeyholderService keys;
    @Autowired com.towinly.family.service.FamilyDelegationService delegation;

    @Test
    void aSuspendedPersonsFriendRequestIsHiddenAndCannotBeAccepted() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        UUID asked = ask(helper, elder).getId();
        assertThat(connectionService.getMyConnections(elder.getId(), null)).hasSize(1);

        adminService.suspendUser(helper.getId());

        assertThat(connectionService.getMyConnections(elder.getId(), null)).isEmpty();
        assertThatThrownBy(() -> answer(elder, asked, true)).hasMessage(NOT_AVAILABLE);
        assertThat(row(asked).getStatus()).isEqualTo(ConnectionStatus.PENDING);
        answer(elder, asked, false);
        assertThat(row(asked).getStatus()).isEqualTo(ConnectionStatus.DECLINED);
    }

    @Test
    void aSuspendedPersonCannotBeAskedToBeAFriend() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        adminService.suspendUser(helper.getId());

        assertThatThrownBy(() -> ask(elder, helper)).hasMessage(NOT_AVAILABLE);
    }

    @Test
    void aSuspendedPersonsFamilyRequestIsHiddenAndCannotBeAccepted() {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);
        UUID link = familyService.createRequest(son.getId(), familyRequest(elder, "elder")).getId();
        assertThat(familyService.getLinks(elder.getId()).getIncomingRequests()).hasSize(1);

        adminService.suspendUser(son.getId());

        assertThat(familyService.getLinks(elder.getId()).getIncomingRequests()).isEmpty();
        assertThatThrownBy(() -> familyService.respond(elder.getId(), link, true)).hasMessage(NOT_AVAILABLE);
        assertThat(familyService.respond(elder.getId(), link, false).getStatus()).isEqualTo(FamilyLinkStatus.DECLINED);
    }

    @Test
    void aSuspendedPersonCannotBeAskedToBeFamily() {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);
        adminService.suspendUser(son.getId());

        assertThatThrownBy(() -> familyService.createRequest(elder.getId(), familyRequest(son, "family")))
                .hasMessage(NOT_AVAILABLE);
    }

    @Test
    void aPausedFriendshipKeepsItsPlaceInTheLimit() {
        User elder = member(UserRole.ELDER);
        friendship(elder, member(UserRole.HELPER), ConnectionType.SOCIAL, ConnectionStatus.PAUSED, TrustLevel.MESSAGING);
        for (int i = 0; i < 9; i++) {
            friendship(elder, member(UserRole.HELPER), ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);
        }

        assertThatThrownBy(() -> ask(elder, member(UserRole.HELPER)))
                .hasMessage("You have reached your limit of friendships. End one first.");
    }

    @Test
    void askingForAKeyWhileUnlinkingLeavesNoAsk() {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);
        UUID link = link(elder, son).getId();

        overlapping(() -> familyService.revoke(elder.getId(), link), () -> keys.invite(elder.getId(), son.getId()));

        assertThat(keys.askedOfMe(son.getId())).isEmpty();
    }

    @Test
    void aHiddenFamilyRequestTakesNoPlaceAndCannotMakeASixthMemberLater() {
        User elder = member(UserRole.ELDER);
        for (int i = 0; i < 4; i++) link(elder, member(UserRole.FAMILY));
        User son = member(UserRole.FAMILY);
        UUID waiting = familyService.createRequest(son.getId(), familyRequest(elder, "elder")).getId();
        User daughter = member(UserRole.FAMILY);
        assertThatThrownBy(() -> familyService.createRequest(daughter.getId(), familyRequest(elder, "elder")))
                .hasMessage("Their family list is full");

        adminService.suspendUser(son.getId());
        UUID hers = familyService.createRequest(daughter.getId(), familyRequest(elder, "elder")).getId();
        familyService.respond(elder.getId(), hers, true);
        adminService.unsuspendUser(son.getId());

        assertThatThrownBy(() -> familyService.respond(elder.getId(), waiting, true)).hasMessage("Family limit reached");
        assertThat(familyService.getLinks(elder.getId()).getActiveLinks()).hasSize(5);
    }

    @Test
    void anInviteStillWaitingOnASuspendedPersonKeepsItsPlace() {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);
        familyService.createRequest(elder.getId(), familyRequest(son, "family"));
        for (int i = 0; i < 4; i++) link(elder, member(UserRole.FAMILY));
        adminService.suspendUser(son.getId());

        assertThatThrownBy(() -> familyService.createRequest(elder.getId(), familyRequest(member(UserRole.FAMILY), "family")))
                .hasMessage("Family limit reached");
    }

    @Test
    void askingForFamilyWhileThePersonIsBeingSuspendedIsRefused() {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);

        Throwable refusal = overlapping(() -> adminService.suspendUser(son.getId()),
                () -> familyService.createRequest(elder.getId(), familyRequest(son, "family")));

        assertThat(refusal).hasMessage(NOT_AVAILABLE);
    }

    @Test
    void aSuspendedPersonCannotBeAskedToHoldAKey() {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);
        link(elder, son);
        adminService.suspendUser(son.getId());

        assertThatThrownBy(() -> keys.invite(elder.getId(), son.getId())).hasMessage(NOT_AVAILABLE);
    }

    @Test
    void familyCannotActForASuspendedElder() {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);
        UUID link = link(elder, son).getId();
        DelegatedPower power = DelegatedPower.values()[0];
        delegation.setPowers(elder.getId(), link, java.util.Set.of(power));
        assertThat(delegation.hasPower(son.getId(), elder.getId(), power)).isTrue();

        adminService.suspendUser(elder.getId());

        assertThat(delegation.hasPower(son.getId(), elder.getId(), power)).isFalse();
    }

    @Test
    void aBlockedHelperNoLongerSeesTheEldersFamily() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        link(elder, member(UserRole.FAMILY));
        sharedFriendship(elder, helper, TrustLevel.TRUSTED);
        assertThat(standings.familyBehind(helper.getId()).getEntries()).hasSize(1);

        blocks.block(elder.getId(), helper.getId());

        assertThat(standings.familyBehind(helper.getId()).getEntries()).isEmpty();
    }

    private static FamilyRequest familyRequest(User target, String side) {
        FamilyRequest request = new FamilyRequest();
        request.setIdentifier(target.getEmail());
        request.setRelationship("Son");
        request.setSide(side);
        return request;
    }

    @Test
    void aTrustStepIsNotFinishedWithASuspendedPerson() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        var friends = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.VERIFIED);
        trustService.confirmTrustLevel(elder.getId(), friends.getId(), new TrustActionRequest());
        adminService.suspendUser(elder.getId());

        assertThatThrownBy(() -> trustService.confirmTrustLevel(helper.getId(), friends.getId(), new TrustActionRequest()))
                .hasMessage(NOT_AVAILABLE);
        assertThat(reload(friends).getCurrentTrustLevel()).isEqualTo(TrustLevel.VERIFIED);
    }
}
