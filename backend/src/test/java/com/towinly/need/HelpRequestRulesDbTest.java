package com.towinly.need;

import com.towinly.common.DbPeople;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ApplicationStatus;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.DelegatedPower;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.need.dto.NeedRequest;
import com.towinly.need.dto.NeedResponse;
import com.towinly.need.entity.Need;
import com.towinly.review.dto.ReviewRequest;
import com.towinly.review.service.ReviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class HelpRequestRulesDbTest extends DbPeople {

    private static final String FULL = "There are already 20 open requests. Please cancel one first.";
    private static final String NOT_NOW = com.towinly.block.service.BlockService.NOT_AVAILABLE;

    @Autowired ReviewService reviewService;

    @Test
    void aRequestStoredWithHalfAPositionComesAfterTheOnesWithADistance() {
        double[] place = quietPlace();
        User helper = member(UserRole.HELPER);
        Need whole = placed(member(UserRole.ELDER), place[0], place[1]);
        Need noLongitude = placed(member(UserRole.ELDER), place[0], null);
        Need noLatitude = placed(member(UserRole.ELDER), null, place[1]);

        List<UUID> near = nearby(helper, place);

        assertThat(near).containsSubsequence(whole.getId(), noLatitude.getId(), noLongitude.getId());
    }

    @Test
    void halfAPositionIsIgnoredWhenPosting() {
        User settled = member(UserRole.ELDER);
        settled.setLocationLat(new BigDecimal("45.48"));
        settled.setLocationLng(new BigDecimal("-73.62"));
        users.save(settled);
        User nowhere = member(UserRole.ELDER);
        User halfStored = member(UserRole.ELDER);
        halfStored.setLocationLat(new BigDecimal("45.48"));
        users.save(halfStored);

        for (boolean latitude : new boolean[]{true, false}) {
            NeedRequest half = asking();
            if (latitude) half.setLocationLat(10.0);
            else half.setLocationLng(10.0);

            Need fromHome = needs.findById(needService.postNeed(settled.getId(), half).getId()).orElseThrow();
            assertThat(fromHome.getLocationLat()).isEqualByComparingTo("45.48");
            assertThat(fromHome.getLocationLng()).isEqualByComparingTo("-73.62");
            for (User without : List.of(nowhere, halfStored)) {
                Need placeless = needs.findById(needService.postNeed(without.getId(), half).getId()).orElseThrow();
                assertThat(placeless.getLocationLat()).isNull();
                assertThat(placeless.getLocationLng()).isNull();
            }
        }
    }

    @Test
    void aSuspendedEldersRequestsLeaveTheListsAndCannotBeAnswered() {
        double[] place = quietPlace();
        User helper = member(UserRole.HELPER);
        User blocked = member(UserRole.ELDER);
        User elder = member(UserRole.ELDER);
        User other = member(UserRole.ELDER);
        Need offered = placed(elder, place[0], place[1]);
        Need untouched = placed(elder, place[0], place[1]);
        Need stillThere = placed(other, place[0], place[1]);
        needService.apply(helper.getId(), offered.getId(), null);

        adminService.suspendUser(elder.getId());

        for (boolean somebodyHidden : new boolean[]{false, true}) {
            if (somebodyHidden) blocks.block(helper.getId(), blocked.getId());
            assertThat(nearby(helper, place)).contains(stillThere.getId()).doesNotContain(offered.getId(), untouched.getId());
            assertThat(needService.getAllOpen(helper.getId()).stream().map(NeedResponse::getId))
                    .contains(stillThere.getId()).doesNotContain(offered.getId(), untouched.getId());
        }
        assertThatThrownBy(() -> needService.apply(helper.getId(), untouched.getId(), null))
                .isInstanceOf(IllegalStateException.class).hasMessage(NOT_NOW);
        assertThatThrownBy(() -> needService.acceptHelper(elder.getId(), offered.getId(), helper.getId()))
                .isInstanceOf(IllegalStateException.class).hasMessage(NOT_NOW);
        needService.apply(helper.getId(), stillThere.getId(), null);

        adminService.unsuspendUser(elder.getId());
        needService.apply(helper.getId(), untouched.getId(), null);
        assertThat(nearby(helper, place)).contains(untouched.getId());
    }

    @Test
    void aSuspendedHelperLeavesTheOffersAndCannotBeChosen() {
        User elder = member(UserRole.ELDER);
        User suspended = member(UserRole.HELPER);
        User other = member(UserRole.HELPER);
        UUID needId = post(elder);
        needService.apply(suspended.getId(), needId, null);
        needService.apply(other.getId(), needId, null);

        adminService.suspendUser(suspended.getId());

        assertThat(needService.getMyNeeds(elder.getId(), 0, 20).getContent().get(0).getApplications())
                .extracting(a -> a.getHelperId()).containsExactly(other.getId());
        assertThat(needService.getOne(elder.getId(), needId).getApplications())
                .extracting(a -> a.getHelperId()).containsExactly(other.getId());
        assertThatThrownBy(() -> needService.acceptHelper(elder.getId(), needId, suspended.getId()))
                .isInstanceOf(IllegalStateException.class).hasMessage(NOT_NOW);
        assertThat(needs.findById(needId).orElseThrow().getStatus()).isEqualTo(NeedStatus.OPEN);
        assertThat(connections.findAllBetweenUsers(elder.getId(), suspended.getId())).isEmpty();
        assertThat(needService.acceptHelper(elder.getId(), needId, other.getId()).getStatus()).isEqualTo(NeedStatus.ASSIGNED);
    }

    @Test
    void anElderHasAtMostTwentyOpenRequestsWhoeverPostsThem() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        UUID link = link(elder, daughter).getId();
        familyService.setDelegatedPowers(elder.getId(), link, Set.of(DelegatedPower.MANAGE_HELP_REQUESTS));
        stored(elder, NeedStatus.COMPLETED);
        stored(elder, NeedStatus.CANCELLED);
        for (int i = 0; i < 19; i++) stored(elder, NeedStatus.OPEN);
        NeedRequest forMum = asking();
        forMum.setOnBehalfOfElderId(elder.getId());
        UUID twentieth = needService.postNeed(daughter.getId(), forMum).getId();

        assertThatThrownBy(() -> post(elder)).isInstanceOf(IllegalStateException.class).hasMessage(FULL);
        assertThatThrownBy(() -> needService.postNeed(daughter.getId(), forMum))
                .isInstanceOf(IllegalStateException.class).hasMessage(FULL);
        needService.cancelNeed(elder.getId(), twentieth);
        post(elder);
        assertThat(needs.countByElderIdAndStatus(elder.getId(), NeedStatus.OPEN)).isEqualTo(20);
    }

    @Test
    void requestsPostedAtTheSameMomentStillStopAtTwenty() {
        User elder = member(UserRole.ELDER);
        for (int i = 0; i < 19; i++) stored(elder, NeedStatus.OPEN);

        assertThat(overlapping(() -> post(elder), () -> post(elder))).hasMessage(FULL);
        assertThat(needs.countByElderIdAndStatus(elder.getId(), NeedStatus.OPEN)).isEqualTo(20);
    }

    @Test
    void aJobReviewIsForAFinishedJobAndTheHelperWhoDidIt() {
        User elder = member(UserRole.ELDER);
        User chosen = member(UserRole.HELPER);
        User notChosen = member(UserRole.HELPER);
        for (User helper : List.of(chosen, notChosen)) {
            friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, TrustLevel.TRUSTED);
        }
        Need running = stored(elder, NeedStatus.ASSIGNED);
        offer(running, chosen, ApplicationStatus.ACCEPTED);
        offer(running, notChosen, ApplicationStatus.REJECTED);
        Need open = stored(elder, NeedStatus.OPEN);
        offer(open, chosen, ApplicationStatus.PENDING);

        assertThatThrownBy(() -> review(elder, chosen, running)).hasMessage("You can review this help once it is done.");
        assertThatThrownBy(() -> review(chosen, elder, running)).hasMessage("You can review this help once it is done.");
        assertThatThrownBy(() -> review(elder, chosen, open)).hasMessage("You can only review the other person from that need");
        needService.complete(elder.getId(), running.getId());
        assertThatThrownBy(() -> review(elder, notChosen, running)).hasMessage("You can only review the other person from that need");
        assertThatThrownBy(() -> review(notChosen, elder, running)).hasMessage("You can only review users from needs you participated in");
        review(elder, chosen, running);
        review(chosen, elder, running);
        assertThat(reviewService.getReviewsForUser(chosen.getId())).hasSize(1);
        assertThat(reviewService.getReviewsForUser(elder.getId())).hasSize(1);
        assertThat(reviewService.getReviewsForUser(notChosen.getId())).isEmpty();
    }

    @Test
    void aRequestWrittenByFamilyWithoutAProfileStillOpens() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        User helper = member(UserRole.HELPER);
        Need written = needs.save(Need.builder().elder(elder).actedBy(daughter).title("Groceries")
                .category(com.towinly.common.enums.NeedCategory.ERRANDS).build());
        needService.apply(helper.getId(), written.getId(), null);

        assertThat(needService.getOne(helper.getId(), written.getId()).getActedByName()).isNotBlank();
        assertThat(needService.getMyApplications(helper.getId()).get(0).getActedByName()).isNotBlank();
        assertThat(needService.getMyNeeds(elder.getId(), 0, 20).getContent().get(0).getActedByName()).isNotBlank();
        assertThat(needService.getAllOpen(helper.getId())).filteredOn(n -> n.getId().equals(written.getId()))
                .singleElement().extracting(NeedResponse::getActedByName).isNotNull();
    }

    private void review(User from, User about, Need need) {
        ReviewRequest request = new ReviewRequest();
        request.setRevieweeId(about.getId());
        request.setNeedId(need.getId());
        request.setRating(5);
        reviewService.submitReview(from.getId(), request);
    }

    private List<UUID> nearby(User helper, double[] place) {
        return needService.browseNearby(helper.getId(), place[0], place[1], 3.0, 0, 100).stream().map(NeedResponse::getId).toList();
    }

    /** Somewhere no other test has put anybody. */
    private static double[] quietPlace() {
        var random = java.util.concurrent.ThreadLocalRandom.current();
        return new double[]{random.nextInt(-3000, 3000) / 50.0, random.nextInt(-8000, 8000) / 50.0};
    }

    private Need placed(User elder, Double lat, Double lng) {
        return needs.save(Need.builder().elder(elder).title("Groceries")
                .category(com.towinly.common.enums.NeedCategory.ERRANDS)
                .locationLat(lat == null ? null : BigDecimal.valueOf(lat))
                .locationLng(lng == null ? null : BigDecimal.valueOf(lng)).build());
    }
}
