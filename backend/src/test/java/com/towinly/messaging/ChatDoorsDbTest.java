package com.towinly.messaging;

import com.towinly.common.DbPeople;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.MessageChannel;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.connection.dto.ConnectionResponse;
import com.towinly.connection.entity.Connection;
import com.towinly.family.entity.FamilyLink;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.HelperProfileRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class ChatDoorsDbTest extends DbPeople {

    @Autowired HelperProfileRepository helperProfiles;

    @Test
    void aClosedFamilyChatIsClosedInBothChannels() {
        User elder = member(UserRole.ELDER);
        User kin = member(UserRole.FAMILY);
        FamilyLink link = link(elder, kin);
        UUID chat = standings.openFamilyMemberChat(kin.getId(), elder.getId());
        for (MessageChannel channel : MessageChannel.values()) say(chat, kin, channel, "Hello");

        familyService.revoke(elder.getId(), link.getId());

        for (MessageChannel channel : MessageChannel.values()) {
            for (User person : new User[]{elder, kin}) {
                assertThatThrownBy(() -> say(chat, person, channel, "Still there?"))
                        .as(channel.name()).isInstanceOf(IllegalStateException.class).hasMessageStartingWith("This chat is closed right now.");
                assertThatThrownBy(() -> messageService.getHistory(chat, person.getId(), channel, PageRequest.of(0, 30)))
                        .as(channel.name()).isInstanceOf(IllegalStateException.class).hasMessageStartingWith("This chat is closed right now.");
            }
        }
    }

    @Test
    void theFamilyUpdatesNeedTheSameTrustStepAsThePrivateChat() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection friends = sharedFriendship(elder, helper, TrustLevel.DISCOVERED);

        for (MessageChannel channel : MessageChannel.values()) {
            for (User person : new User[]{elder, helper}) {
                assertThatThrownBy(() -> say(friends.getId(), person, channel, "Hello"))
                        .as(channel.name()).isInstanceOf(IllegalStateException.class).hasMessage("Trust level too low to message");
                assertThat(messageService.getHistory(friends.getId(), person.getId(), channel, PageRequest.of(0, 30))).isEmpty();
            }
        }
        friends.setCurrentTrustLevel(TrustLevel.MESSAGING);
        connections.save(friends);
        for (MessageChannel channel : MessageChannel.values()) say(friends.getId(), helper, channel, "Hello");
        assertThat(wordsIn(friends.getId())).hasSize(2);
    }

    @Test
    void aClosedFamilyChatShowsNoUnreadMessagesInTheList() {
        User elder = member(UserRole.ELDER);
        User kin = member(UserRole.FAMILY);
        FamilyLink link = link(elder, kin);
        UUID chat = standings.openFamilyMemberChat(kin.getId(), elder.getId());
        say(chat, kin, MAIN, "Hello Mum");
        assertThat(card(elder, chat).getUnreadCount()).isEqualTo(1);

        familyService.revoke(elder.getId(), link.getId());

        assertThat(card(elder, chat).getUnreadCount()).isZero();
        assertThat(messageService.unreadConversationCount(elder.getId())).isZero();
    }

    @Test
    void familyMayWriteInAnEarlyFriendshipWhileSharedTrustJoinsThem() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        User helper = member(UserRole.BOTH);
        link(elder, daughter);
        Connection shared = sharedFriendship(elder, helper, TrustLevel.MESSAGING);
        Connection early = friendship(daughter, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.DISCOVERED);

        say(early.getId(), daughter, MAIN, "Thank you for helping Mum");
        say(early.getId(), helper, MAIN, "With pleasure");
        assertThat(card(daughter, early.getId()).isOpenToFamily()).isTrue();

        connectionService.setFamilyVisibility(elder.getId(), shared.getId(), false);
        assertThat(card(daughter, early.getId()).isOpenToFamily()).isFalse();
        assertThatThrownBy(() -> say(early.getId(), daughter, MAIN, "Hello?")).hasMessage("Trust level too low to message");
    }

    @Test
    void aFriendshipIsMarkedOpenToFamilyOnlyBeforeItsFirstTrustStep() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        link(elder, daughter);
        Connection friends = friendship(elder, daughter, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.DISCOVERED);
        assertThat(card(daughter, friends.getId()).isOpenToFamily()).isTrue();
        assertThat(card(elder, friends.getId()).isOpenToFamily()).isTrue();

        friends.setCurrentTrustLevel(TrustLevel.MESSAGING);
        connections.save(friends);

        assertThat(card(daughter, friends.getId()).isOpenToFamily()).isFalse();
        say(friends.getId(), daughter, MAIN, "Hello Mum");
    }

    @Test
    void aFriendsCardShowsTheAgeFromTheirBirthday() {
        User elder = member(UserRole.ELDER);
        User born = member(UserRole.HELPER);
        born.setDateOfBirth(LocalDate.now(java.time.ZoneOffset.UTC).minusYears(41));
        users.save(born);
        User typed = member(UserRole.HELPER);
        for (User helper : new User[]{born, typed}) {
            helperProfiles.save(HelperProfile.builder().user(helper).name("Sam").age(30).build());
        }
        Connection one = friendship(elder, born, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);
        Connection two = friendship(typed, elder, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.MESSAGING);

        assertThat(card(elder, one.getId()).getOtherUserAge()).isEqualTo(41);
        assertThat(card(elder, two.getId()).getOtherUserAge()).isEqualTo(30);
    }

    private ConnectionResponse card(User viewer, UUID chat) {
        return connectionService.getMyConnections(viewer.getId(), null).stream()
                .filter(c -> c.getId().equals(chat)).findFirst().orElseThrow();
    }
}
