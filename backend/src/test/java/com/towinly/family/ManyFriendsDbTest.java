package com.towinly.family;

import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.NeedCategory;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.connection.service.ConnectionService;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.family.service.FamilyJourneyService;
import com.towinly.need.entity.Need;
import com.towinly.need.entity.NeedApplication;
import com.towinly.need.repository.NeedApplicationRepository;
import com.towinly.need.repository.NeedRepository;
import com.towinly.need.service.NeedService;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.review.entity.Review;
import com.towinly.review.repository.ReviewRepository;
import com.towinly.review.service.ReviewService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Collection;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** A page asks the database a fixed number of questions, however many friends somebody has. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class ManyFriendsDbTest {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ManyFriendsDbTest.class);
    private static final int FRIENDS = 100;
    private static final int REQUESTS = 20;

    @Autowired EntityManagerFactory factory;
    @Autowired UserRepository users;
    @Autowired HelperProfileRepository profiles;
    @Autowired ConnectionRepository connections;
    @Autowired FamilyLinkRepository familyLinks;
    @Autowired NeedRepository needs;
    @Autowired NeedApplicationRepository offers;
    @Autowired ReviewRepository reviews;
    @Autowired ConnectionService connectionService;
    @Autowired FamilyJourneyService journeys;
    @Autowired ReviewService reviewService;
    @Autowired NeedService needService;

    @Test
    void theFriendsListDoesNotAskOncePerFriend() {
        User elder = elderWithFriends(TrustLevel.TRUSTED);

        assertThat(questions("friends", FRIENDS, () -> connectionService.getMyConnections(elder.getId(), null))).isLessThan(20);
        assertThat(questions("active friends", FRIENDS,
                () -> connectionService.getMyConnections(elder.getId(), ConnectionStatus.ACTIVE))).isLessThan(20);
    }

    @Test
    void newFriendsDoNotSlowTheListDownEither() {
        User elder = elderWithFriends(TrustLevel.DISCOVERED);
        link(elder);

        assertThat(questions("new friends", FRIENDS, () -> connectionService.getMyConnections(elder.getId(), null))).isLessThan(20);
    }

    @Test
    void theFamilyPageDoesNotAskOncePerFriend() {
        User elder = elderWithFriends(TrustLevel.TRUSTED);
        User daughter = link(elder);

        assertThat(questions("family page", FRIENDS,
                () -> journeys.getJourney(daughter.getId()).getElders().get(0).getSharedHelpers())).isLessThan(20);
    }

    @Test
    void reviewsDoNotAskOncePerReview() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        for (int i = 0; i < FRIENDS; i++) {
            User helper = helper(i);
            Need need = request(member(UserRole.ELDER), null);
            reviews.save(Review.builder().reviewer(helper).reviewee(elder).need(need).actedBy(daughter).rating(5).build());
        }

        assertThat(questions("reviews", FRIENDS, () -> reviewService.getReviewsForUser(elder.getId()))).isLessThan(20);
    }

    @Test
    void myRequestsDoNotAskOncePerRequest() {
        User elder = member(UserRole.ELDER);
        for (int i = 0; i < REQUESTS; i++) {
            Need need = request(elder, member(UserRole.FAMILY));
            offers.save(NeedApplication.builder().need(need).helper(helper(i)).build());
        }

        assertThat(questions("my requests", REQUESTS,
                () -> needService.getMyNeeds(elder.getId(), 0, REQUESTS).getContent())).isLessThan(20);
    }

    @Test
    void theOpenRequestsDoNotAskOncePerRequest() {
        User helper = member(UserRole.HELPER);
        for (int i = 0; i < REQUESTS; i++) request(member(UserRole.ELDER), member(UserRole.FAMILY));

        assertThat(questions("open requests", REQUESTS, () -> needService.getAllOpen(helper.getId()))).isLessThan(20);
    }

    private long questions(String page, int rows, Supplier<Collection<?>> load) {
        load.get();
        Statistics counted = factory.unwrap(SessionFactory.class).getStatistics();
        counted.setStatisticsEnabled(true);
        counted.clear();
        Collection<?> loaded = load.get();
        long asked = counted.getPrepareStatementCount();
        counted.setStatisticsEnabled(false);
        assertThat(loaded).hasSize(rows);
        log.info("{} with {} rows: {} database questions", page, rows, asked);
        return asked;
    }

    private User elderWithFriends(TrustLevel level) {
        User elder = member(UserRole.ELDER);
        for (int i = 0; i < FRIENDS; i++) {
            connections.save(Connection.builder().userA(elder).userB(helper(i)).initiatedBy(elder)
                    .type(ConnectionType.SOCIAL).status(ConnectionStatus.ACTIVE).currentTrustLevel(level)
                    .sharedWithFamily(true).build());
        }
        return elder;
    }

    private Need request(User elder, User writer) {
        return needs.save(Need.builder().elder(elder).actedBy(writer).title("Groceries").category(NeedCategory.ERRANDS).build());
    }

    private User link(User elder) {
        User daughter = member(UserRole.FAMILY);
        familyLinks.save(FamilyLink.builder().elder(elder).familyUser(daughter).initiatedBy(elder)
                .relationship("Daughter").status(FamilyLinkStatus.ACTIVE).build());
        return daughter;
    }

    private User helper(int i) {
        User helper = member(UserRole.HELPER);
        profiles.save(HelperProfile.builder().user(helper).name("Helper " + i).age(30).build());
        return helper;
    }

    private User member(UserRole role) {
        String name = "mf" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(role).emailVerified(true).build());
    }
}
