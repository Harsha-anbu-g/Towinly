package com.towinly.discovery;

import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.discovery.dto.DiscoveredUserResponse;
import com.towinly.discovery.dto.DiscoveryFilter;
import com.towinly.discovery.service.DiscoveryService;
import com.towinly.profile.dto.ElderProfileRequest;
import com.towinly.profile.dto.HelperProfileRequest;
import com.towinly.profile.service.ProfileService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class DiscoveryDbTest {

    @Autowired DiscoveryService discovery;
    @Autowired ProfileService profiles;
    @Autowired UserRepository users;
    @Autowired ConnectionRepository connections;
    @Autowired com.towinly.block.service.BlockService blocks;
    @Autowired JdbcTemplate sql;
    @Autowired EntityManagerFactory entityManagers;

    private double lat;
    private double lng;

    @BeforeEach
    void aPlaceOfItsOwn() {
        lat = ThreadLocalRandom.current().nextInt(-3000, 3000) / 50.0;
        lng = ThreadLocalRandom.current().nextInt(-8000, 8000) / 50.0;
    }

    @Test
    void onlyHelpersAreListedAsHelpersAndOnlyEldersAsElders() {
        User elder = elder("Rose");
        User helper = helper("Tom");
        User both = helper("Bea", UserRole.BOTH);
        profiles.createOrUpdateElderProfile(both.getId(), elderForm("Bea"));
        User daughter = helper("Dana", UserRole.FAMILY);
        User son = place(member(UserRole.FAMILY));
        profiles.createOrUpdateElderProfile(son.getId(), elderForm("Sam"));
        User changedSides = place(member(UserRole.HELPER));
        profiles.createOrUpdateElderProfile(changedSides.getId(), elderForm("Once an elder"));

        assertThat(names(discovery.discoverHelpers(elder.getId(), near()))).containsExactlyInAnyOrder("Tom", "Bea");
        assertThat(names(discovery.discoverElders(helper.getId(), near()))).containsExactlyInAnyOrder("Rose", "Bea");
        assertThat(names(discovery.discoverElders(daughter.getId(), near()))).containsExactlyInAnyOrder("Rose", "Bea");
    }

    @Test
    void someoneWithoutAPlaceIsNotOfferedFamilyMembersEither() {
        User daughter = helper("Dana", UserRole.FAMILY);
        helper("Tom");
        User nowhere = member(UserRole.ELDER);
        DiscoveryFilter all = new DiscoveryFilter();

        List<UUID> shown = new ArrayList<>();
        for (int page = 0; ; page++) {
            all.setPage(page);
            List<DiscoveredUserResponse> some = discovery.discoverHelpers(nowhere.getId(), all);
            if (some.isEmpty()) break;
            some.forEach(person -> shown.add(person.getUserId()));
        }

        assertThat(shown).isNotEmpty().doesNotContain(daughter.getId());
    }

    @Test
    void peopleYouAlreadyKnowNeverTakeTheirPlaceFromANewPerson() {
        User elder = elder("Rose");
        ConnectionStatus[] live = {ConnectionStatus.PENDING, ConnectionStatus.ACTIVE, ConnectionStatus.PAUSED};
        for (int i = 0; i < DiscoveryFilter.MAX_PAGE_SIZE; i++) {
            User friend = helper("Friend");
            friends(i % 2 == 0 ? elder : friend, i % 2 == 0 ? friend : elder, live[i % 3]);
        }
        User ended = helper("Ended");
        friends(elder, ended, ConnectionStatus.ENDED);
        User newcomer = helper("Newcomer");
        users.findById(newcomer.getId()).ifPresent(person -> {
            person.setLocationLat(BigDecimal.valueOf(lat + 0.04));
            users.save(person);
        });

        List<DiscoveredUserResponse> first = discovery.discoverHelpers(elder.getId(), near());
        DiscoveryFilter next = near();
        next.setPage(1);

        assertThat(first).hasSize(50);
        assertThat(names(first).subList(0, 3)).containsExactly("Ended", "Newcomer", "Friend");
        assertThat(names(discovery.discoverHelpers(elder.getId(), next))).containsExactly("Friend", "Friend");
        assertThat(names(discovery.discoverElders(ended.getId(), near())))
                .containsExactly("Rose");
    }

    @Test
    void theAgeOnACardChangesOnTheBirthday() {
        User elder = elder("Rose");
        User helper = helper("Tom");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        sql.update("UPDATE users SET date_of_birth = ? WHERE id = ?", today.minusYears(41), helper.getId());
        sql.update("UPDATE users SET date_of_birth = ? WHERE id = ?", today.minusYears(75).plusDays(1), elder.getId());
        sql.update("UPDATE helper_profiles SET age = 40 WHERE user_id = ?", helper.getId());
        sql.update("UPDATE elder_profiles SET age = 60 WHERE user_id = ?", elder.getId());

        assertThat(discovery.discoverHelpers(elder.getId(), near()).get(0).getAge()).isEqualTo(41);
        assertThat(discovery.discoverElders(helper.getId(), near()).get(0).getAge()).isEqualTo(74);
    }

    @Test
    void aSharedFriendIsNotNamedWhenOneOfThemBlockedTheOther() {
        User elder = elder("Rose");
        User shared = helper("Shared");
        friends(elder, shared, ConnectionStatus.ACTIVE);
        User blocked = helper("Blocked");
        User blocker = helper("Blocker");
        User friend = helper("Friend");
        blocks.block(shared.getId(), blocked.getId());
        blocks.block(blocker.getId(), shared.getId());
        for (User person : List.of(blocked, blocker, friend)) friends(shared, person, ConnectionStatus.ACTIVE);

        assertThat(discovery.discoverHelpers(elder.getId(), near()).stream()
                .filter(person -> person.getMutualCount() > 0).map(DiscoveredUserResponse::getName)).containsExactly("Friend");
    }

    @Test
    void aFullPageCostsAsManyQueriesAsAShortOne() {
        User elder = elder("Rose");
        List<User> circle = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            User friend = helper("Known");
            friends(elder, friend, ConnectionStatus.ACTIVE);
            circle.add(friend);
        }
        List<User> nearby = new ArrayList<>();
        for (int i = 0; i < 50; i++) nearby.add(helper("New"));
        for (int i = 0; i < 50; i++) friends(circle.get(i % 8), nearby.get(i), ConnectionStatus.ACTIVE);
        DiscoveryFilter five = near();
        five.setSize(5);

        long few = queriesFor(() -> assertThat(discovery.discoverHelpers(elder.getId(), five)).hasSize(5));
        long many = queriesFor(() -> assertThat(discovery.discoverHelpers(elder.getId(), near()))
                .hasSize(50).allSatisfy(person -> assertThat(person.getMutualFriends()).isNotEmpty()));

        assertThat(many - few).isLessThanOrEqualTo(10);
    }

    private long queriesFor(Runnable read) {
        Statistics counts = entityManagers.unwrap(SessionFactory.class).getStatistics();
        counts.setStatisticsEnabled(true);
        long before = counts.getPrepareStatementCount();
        read.run();
        long after = counts.getPrepareStatementCount();
        counts.setStatisticsEnabled(false);
        return after - before;
    }

    private DiscoveryFilter near() {
        return new DiscoveryFilter();
    }

    private static List<String> names(List<DiscoveredUserResponse> people) {
        return people.stream().map(DiscoveredUserResponse::getName).toList();
    }

    private void friends(User a, User b, ConnectionStatus status) {
        connections.save(Connection.builder().userA(a).userB(b).initiatedBy(a).type(ConnectionType.SOCIAL)
                .status(status).currentTrustLevel(TrustLevel.MESSAGING).build());
    }

    private User elder(String name) {
        User user = place(member(UserRole.ELDER));
        profiles.createOrUpdateElderProfile(user.getId(), elderForm(name));
        return user;
    }

    private User helper(String name) {
        return helper(name, UserRole.HELPER);
    }

    private User helper(String name, UserRole role) {
        User user = place(member(role));
        HelperProfileRequest form = new HelperProfileRequest();
        form.setName(name);
        form.setAge(40);
        profiles.createOrUpdateHelperProfile(user.getId(), form);
        return user;
    }

    private static ElderProfileRequest elderForm(String name) {
        ElderProfileRequest form = new ElderProfileRequest();
        form.setName(name);
        form.setAge(74);
        return form;
    }

    private User place(User user) {
        user.setLocationLat(BigDecimal.valueOf(lat));
        user.setLocationLng(BigDecimal.valueOf(lng));
        return users.save(user);
    }

    private User member(UserRole role) {
        String name = "near" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name).passwordHash("x")
                .role(role).emailVerified(true).build());
    }
}
