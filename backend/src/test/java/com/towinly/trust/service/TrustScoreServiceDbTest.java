package com.towinly.trust.service;

import com.towinly.admin.AdminService;
import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ApplicationStatus;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.NeedCategory;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.TrustScoreService;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.need.entity.Need;
import com.towinly.need.entity.NeedApplication;
import com.towinly.need.repository.NeedApplicationRepository;
import com.towinly.need.repository.NeedRepository;
import com.towinly.need.service.NeedService;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.review.entity.Review;
import com.towinly.review.repository.ReviewRepository;
import com.towinly.trust.dto.TrustScoreBreakdownResponse;
import com.towinly.trust.dto.TrustScoreBreakdownResponse.CustomerCard;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class TrustScoreServiceDbTest {

    @Autowired TrustScoreService scores;
    @Autowired NeedService needService;
    @Autowired AdminService adminService;
    @Autowired BlockService blockService;
    @Autowired UserRepository users;
    @Autowired HelperProfileRepository helperProfiles;
    @Autowired ConnectionRepository connections;
    @Autowired NeedRepository needs;
    @Autowired NeedApplicationRepository applications;
    @Autowired ReviewRepository reviews;
    @Autowired TransactionTemplate transactions;
    @Autowired EntityManagerFactory factory;

    @Test
    void finishingManyJobsAtTheSameMomentLosesNoPoint() throws Exception {
        for (int round = 0; round < 10; round++) {
            User helper = member(UserRole.HELPER);
            List<Runnable> finishes = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                User elder = member(UserRole.ELDER);
                friends(elder, helper, null);
                UUID job = assignedJob(elder, helper);
                finishes.add(() -> needService.complete(elder.getId(), job));
            }

            assertThat(atOnce(finishes)).isEmpty();

            assertThat(reload(helper).getTrustScore()).as("round " + round).isEqualTo(6 * 7.0);
        }
    }

    @Test
    void refreshingThePeopleOfOneFriendshipFromEverySideNeverStops() throws Exception {
        User a = member(UserRole.BOTH);
        User b = member(UserRole.BOTH);
        friends(a, b, TrustLevel.TRUSTED);
        List<Runnable> work = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            int turn = i;
            work.add(() -> {
                for (int n = 0; n < 15; n++) {
                    switch (turn % 4) {
                        case 0 -> scores.recalculateAll(a.getId(), b.getId());
                        case 1 -> scores.recalculateAll(b.getId(), a.getId());
                        case 2 -> adminService.approveVerification(a.getId());
                        default -> adminService.rejectVerification(b.getId());
                    }
                }
            });
        }

        assertThat(atOnce(work)).isEmpty();

        for (User one : List.of(a, b)) {
            assertThat(reload(one).getTrustScore()).isEqualTo(scores.getMyScoreBreakdown(one.getId()).getTotalScore());
        }
    }

    @Test
    void aScoreCountsWhatWasSavedAfterThePersonWasRead() {
        User helper = member(UserRole.HELPER);

        transactions.executeWithoutResult(tx -> {
            users.findById(helper.getId()).orElseThrow().setCity("Laval");
            onAnotherConnection(() -> transactions.executeWithoutResult(other -> {
                User same = reload(helper);
                same.setPhoneVerified(true);
                same.setVerificationStatus(VerificationStatus.VERIFIED);
            }));
            scores.recalculate(helper.getId());
        });

        User after = reload(helper);
        assertThat(after.getTrustScore()).isEqualTo(1.0);
        assertThat(after.getCity()).isEqualTo("Laval");
        assertThat(after.isPhoneVerified()).isTrue();
    }

    @Test
    void somebodyBehindABlockIsNotOnTheScorePageAndTheTotalStaysTrue() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        User other = member(UserRole.HELPER);
        friends(elder, helper, TrustLevel.TRUSTED);
        friends(elder, other, TrustLevel.MESSAGING);
        blockService.block(elder.getId(), helper.getId());

        TrustScoreBreakdownResponse hers = scores.getMyScoreBreakdown(elder.getId());
        assertThat(hers.getTotalScore()).isEqualTo(9.0);
        assertThat(hers.getCustomers()).extracting(CustomerCard::getRooting).containsExactly(2);

        TrustScoreBreakdownResponse his = scores.getMyScoreBreakdown(helper.getId());
        assertThat(his.getTotalScore()).isEqualTo(7.0);
        assertThat(his.getCustomers()).isEmpty();
    }

    @Test
    void theScorePageAsksTheDatabaseAsOftenForManyFriendsAsForAFew() {
        assertThat(questionsFor(elderWithFriends(15))).isEqualTo(questionsFor(elderWithFriends(3)));
    }

    private long questionsFor(User elder) {
        Statistics statistics = factory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            assertThat(scores.getMyScoreBreakdown(elder.getId()).getCustomers())
                    .allSatisfy(card -> assertThat(card.getCustomerName()).startsWith("Friend "));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private User elderWithFriends(int count) {
        User elder = member(UserRole.ELDER);
        for (int i = 0; i < count; i++) {
            User helper = member(UserRole.HELPER);
            helperProfiles.save(HelperProfile.builder().user(helper).name("Friend " + i).age(30).build());
            friends(elder, helper, TrustLevel.TRUSTED);
            Need need = needs.save(Need.builder().elder(elder).title("Groceries").category(NeedCategory.ERRANDS)
                    .status(NeedStatus.COMPLETED).build());
            reviews.save(Review.builder().reviewer(helper).reviewee(elder).need(need).rating(5).build());
        }
        return elder;
    }

    private UUID assignedJob(User elder, User helper) {
        Need need = needs.save(Need.builder().elder(elder).title("Groceries").category(NeedCategory.ERRANDS)
                .status(NeedStatus.ASSIGNED).build());
        applications.save(NeedApplication.builder().need(need).helper(helper).status(ApplicationStatus.ACCEPTED).build());
        return need.getId();
    }

    private void friends(User a, User b, TrustLevel banked) {
        connections.save(Connection.builder().userA(a).userB(b).initiatedBy(b).status(ConnectionStatus.ACTIVE)
                .currentTrustLevel(banked == null ? TrustLevel.TRUSTED : banked).bankedTrustLevel(banked).build());
    }

    private User member(UserRole role) {
        String name = "ts" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(role).emailVerified(true).build());
    }

    private User reload(User user) {
        return users.findById(user.getId()).orElseThrow();
    }

    private static void onAnotherConnection(Runnable work) {
        try {
            assertThat(atOnce(List.of(work))).isEmpty();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Exception> atOnce(List<Runnable> work) throws Exception {
        CyclicBarrier start = new CyclicBarrier(work.size());
        List<Exception> problems = Collections.synchronizedList(new ArrayList<>());
        Thread[] all = work.stream().map(one -> new Thread(() -> {
            try {
                start.await();
                one.run();
            } catch (Exception e) {
                problems.add(e);
            }
        })).toArray(Thread[]::new);
        Arrays.stream(all).forEach(Thread::start);
        for (Thread thread : all) thread.join();
        return problems;
    }
}
