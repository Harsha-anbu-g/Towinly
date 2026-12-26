package com.towinly.notification;

import com.towinly.common.DbPeople;
import com.towinly.common.entity.User;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.connection.entity.Connection;
import com.towinly.notification.service.ExpoPushService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class PushRulesDbTest extends DbPeople {

    @MockitoBean ExpoPushService pushes;

    @Test
    void offeringAgainAndAgainRingsTheEldersPhoneOnce() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        User another = member(UserRole.HELPER);
        UUID needId = post(elder);

        for (int i = 0; i < 4; i++) {
            needService.apply(helper.getId(), needId, null);
            needService.withdrawApplication(helper.getId(), needId);
        }
        needService.apply(helper.getId(), needId, null);
        verifyPushes(elder, 1);

        needService.apply(another.getId(), needId, null);
        verifyPushes(elder, 2);
        needService.apply(helper.getId(), post(elder), null);
        verifyPushes(elder, 3);
        assertThat(offers.findByNeedId(needId)).hasSize(2);
    }

    @Test
    void anUpdateRingsNobodyWhoIsHiddenFromTheWriter() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        User daughter = member(UserRole.FAMILY);
        link(elder, daughter);
        Connection shared = sharedFriendship(elder, helper, TrustLevel.TRUSTED);
        say(shared.getId(), daughter, UPDATES, "Hello both");
        verifyPushes(elder, 1);
        verifyPushes(helper, 1);

        blocks.block(helper.getId(), daughter.getId());
        clearInvocations(pushes);
        say(shared.getId(), daughter, UPDATES, "Is Tuesday fine?");

        verifyPushes(elder, 1);
        verifyPushes(helper, 0);
        assertThat(wordsIn(shared.getId())).containsExactly("Hello both", "Is Tuesday fine?");
    }

    @Test
    void anUpdateRingsNobodyWhoseChatIsShutByABlock() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        User daughter = member(UserRole.FAMILY);
        link(elder, daughter);
        Connection shared = sharedFriendship(elder, helper, TrustLevel.TRUSTED);
        blocks.block(elder.getId(), helper.getId());
        clearInvocations(pushes);

        say(shared.getId(), daughter, UPDATES, "Is Tuesday fine?");

        verify(pushes, never()).sendToUser(any(), any(), any(), any());
        assertThat(wordsIn(shared.getId())).containsExactly("Is Tuesday fine?");
    }

    private void verifyPushes(User person, int howMany) {
        verify(pushes, times(howMany)).sendToUser(eq(person.getId()), any(), any(), any());
    }
}
