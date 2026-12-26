package com.towinly.family;

import com.towinly.auth.security.JwtUtil;
import com.towinly.block.service.BlockService;
import com.towinly.common.DbPeople;
import com.towinly.common.entity.User;
import com.towinly.common.enums.DelegatedPower;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.UserRole;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.service.FamilyDelegationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class FamilyPowersDbTest extends DbPeople {

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired FamilyDelegationService powers;

    @Test
    void acrossABlockNobodyBecomesFamilyButANoStillWorks() {
        for (boolean elderBlocks : new boolean[]{true, false}) {
            User elder = member(UserRole.ELDER);
            User daughter = member(UserRole.FAMILY);
            FamilyLink asked = link(elder, daughter, FamilyLinkStatus.PENDING);
            blocks.block((elderBlocks ? elder : daughter).getId(), (elderBlocks ? daughter : elder).getId());

            assertThatThrownBy(() -> familyService.respond(elder.getId(), asked.getId(), true))
                    .isInstanceOf(IllegalStateException.class).hasMessage(BlockService.NOT_AVAILABLE);
            assertThat(state(asked)).isEqualTo(FamilyLinkStatus.PENDING);

            familyService.respond(elder.getId(), asked.getId(), false);
            assertThat(state(asked)).isNotIn(FamilyLinkStatus.PENDING, FamilyLinkStatus.ACTIVE);
        }
    }

    @Test
    void acrossABlockNoPowerIsAskedForOrGivenButANoStillWorks() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        FamilyLink link = link(elder, daughter);
        UUID asked = powers.requestPower(daughter.getId(), link.getId(), DelegatedPower.LEAVE_REVIEWS).getId();
        blocks.block(elder.getId(), daughter.getId());

        assertThatThrownBy(() -> powers.requestPower(daughter.getId(), link.getId(), DelegatedPower.ADVANCE_TRUST))
                .isInstanceOf(IllegalStateException.class).hasMessage(BlockService.NOT_AVAILABLE);
        assertThatThrownBy(() -> powers.respondToRequest(elder.getId(), asked, true))
                .isInstanceOf(IllegalStateException.class).hasMessage(BlockService.NOT_AVAILABLE);
        assertThat(granted(elder, daughter)).isZero();

        powers.respondToRequest(elder.getId(), asked, false);
        assertThat(powers.pendingRequests(elder.getId(), daughter.getId())).isEmpty();
        assertThat(granted(elder, daughter)).isZero();
    }

    @Test
    void aCancelledFamilyRequestIsNeverBroughtBackByAYes() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        FamilyLink asked = link(elder, daughter, FamilyLinkStatus.PENDING);

        Throwable refused = overlapping(() -> familyService.revoke(daughter.getId(), asked.getId()),
                () -> familyService.respond(elder.getId(), asked.getId(), true));

        assertThat(refused).hasMessage("This family request is no longer pending");
        assertThat(state(asked)).isEqualTo(FamilyLinkStatus.REVOKED);
    }

    @Test
    void anEndedFamilyLinkNeverKeepsAPowerGivenAtTheSameMoment() {
        for (String way : new String[]{"set", "answer"}) {
            User elder = member(UserRole.ELDER);
            User daughter = member(UserRole.FAMILY);
            FamilyLink link = link(elder, daughter);
            UUID asked = way.equals("set") ? null
                    : powers.requestPower(daughter.getId(), link.getId(), DelegatedPower.LEAVE_REVIEWS).getId();

            Throwable refused = overlapping(() -> familyService.revoke(daughter.getId(), link.getId()),
                    () -> {
                        if (way.equals("set")) familyService.setDelegatedPowers(elder.getId(), link.getId(), Set.of(DelegatedPower.LEAVE_REVIEWS));
                        else powers.respondToRequest(elder.getId(), asked, true);
                    });

            assertThat(refused).as(way).isInstanceOfAny(IllegalStateException.class, IllegalArgumentException.class);
            assertThat(granted(elder, daughter)).as(way).isZero();
            assertThat(state(link)).as(way).isEqualTo(FamilyLinkStatus.REVOKED);
        }
    }

    @Test
    void anEmptyValueInTheListOfPermissionsIsAnsweredPlainlyAndChangesNothing() throws Exception {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        FamilyLink link = link(elder, daughter);
        set(elder, link, "[\"LEAVE_REVIEWS\"]").andExpect(status().isOk());

        for (String odd : new String[]{"[null]", "[null,\"ADVANCE_TRUST\"]"}) {
            set(elder, link, odd).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message")
                    .value("We couldn't read that request. Please check the values and try again."));
        }
        assertThat(powers.grantedPowers(elder.getId(), daughter.getId())).containsExactly(DelegatedPower.LEAVE_REVIEWS);

        set(elder, link, "[]").andExpect(status().isOk());
        assertThat(granted(elder, daughter)).isZero();
        set(elder, link, "null").andExpect(status().isOk());
    }

    private ResultActions set(User elder, FamilyLink link, String powers) throws Exception {
        return mvc.perform(put("/api/family/links/" + link.getId() + "/powers")
                .header("Authorization", "Bearer " + jwtUtil.generateToken(elder.getId().toString(), elder.getEmail(),
                        elder.getRole().name(), elder.getTokenVersion(), true))
                .contentType(MediaType.APPLICATION_JSON).content("{\"powers\":" + powers + "}"));
    }

    private FamilyLinkStatus state(FamilyLink link) {
        return familyLinks.findById(link.getId()).orElseThrow().getStatus();
    }

    private int granted(User elder, User family) {
        return sql.queryForObject("SELECT count(*) FROM family_delegated_powers WHERE elder_id = ? AND family_user_id = ?",
                Integer.class, elder.getId(), family.getId());
    }
}
