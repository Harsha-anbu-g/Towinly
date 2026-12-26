package com.towinly.admin;

import com.jayway.jsonpath.JsonPath;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ApplicationStatus;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.NeedCategory;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.ReunionOrganiserKind;
import com.towinly.common.enums.ReunionStep;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.common.repository.UserRepository;
import com.towinly.auth.security.JwtUtil;
import com.towinly.common.service.TrustScoreService;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.messaging.entity.Message;
import com.towinly.messaging.repository.MessageRepository;
import com.towinly.need.entity.Need;
import com.towinly.need.entity.NeedApplication;
import com.towinly.need.repository.NeedApplicationRepository;
import com.towinly.need.repository.NeedRepository;
import com.towinly.notification.entity.PushToken;
import com.towinly.notification.repository.PushTokenRepository;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.report.entity.Report;
import com.towinly.report.repository.ReportRepository;
import com.towinly.reunion.entity.Reunion;
import com.towinly.reunion.repository.ReunionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class AdminServiceDbTest {

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired JdbcTemplate sql;
    @Autowired CacheManager caches;
    @Autowired AdminService adminService;
    @Autowired TrustScoreService scores;
    @Autowired UserRepository users;
    @Autowired HelperProfileRepository helperProfiles;
    @Autowired ConnectionRepository connections;
    @Autowired ReunionRepository reunions;
    @Autowired PushTokenRepository pushTokens;
    @Autowired NeedRepository needs;
    @Autowired NeedApplicationRepository applications;
    @Autowired MessageRepository messages;
    @Autowired ReportRepository reports;

    @Test
    void suspendingSilencesTheirPhonesAndGivesReunionsBackButKeepsJobsAndFriends() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection friendship = friends(elder, helper);
        Reunion reunion = reunions.save(Reunion.builder().elder(elder).organiser(helper)
                .organiserKind(ReunionOrganiserKind.HELPER).institution("Class of 1968").step(ReunionStep.PLAN).build());
        pushTokens.save(PushToken.builder().user(helper).token("ExponentPushToken[" + UUID.randomUUID() + "]")
                .platform("ios").updatedAt(LocalDateTime.now()).build());
        Need need = need(elder, NeedStatus.ASSIGNED);
        NeedApplication job = applications.save(NeedApplication.builder().need(need).helper(helper)
                .status(ApplicationStatus.ACCEPTED).build());

        adminService.suspendUser(helper.getId());

        assertThat(reload(helper).getIsActive()).isFalse();
        assertThat(pushTokens.findAllByUserId(helper.getId())).isEmpty();
        Reunion after = reunions.findById(reunion.getId()).orElseThrow();
        assertThat(after.getOrganiser()).isNull();
        assertThat(after.getStep()).isEqualTo(ReunionStep.ORGANISER);
        assertThat(connections.findById(friendship.getId()).orElseThrow().getStatus()).isEqualTo(ConnectionStatus.ACTIVE);
        assertThat(applications.findById(job.getId()).orElseThrow().getStatus()).isEqualTo(ApplicationStatus.ACCEPTED);

        adminService.unsuspendUser(helper.getId());

        assertThat(reload(helper).getIsActive()).isTrue();
    }

    @Test
    void theNearbyListsAreReadAgainAfterEveryChangeAnAdminMakesToSomebody() {
        Map<String, Consumer<UUID>> changes = Map.of(
                "suspend", adminService::suspendUser,
                "lift", adminService::unsuspendUser,
                "photo", adminService::deleteUserPhoto,
                "approve", adminService::approveVerification,
                "reject", adminService::rejectVerification,
                "delete", id -> adminService.deleteUser(UUID.randomUUID(), id));
        changes.forEach((name, change) -> {
            UUID person = member(UserRole.HELPER).getId();
            for (String list : List.of("discovery-elders", "discovery-helpers")) caches.getCache(list).put("somebody", "old");

            change.accept(person);

            for (String list : List.of("discovery-elders", "discovery-helpers")) {
                assertThat(caches.getCache(list).get("somebody")).as(name + " " + list).isNull();
            }
        });
    }

    @Test
    void theScoreOthersSeeDropsWhenThePhotoOrTheIdCheckGoes() {
        User helper = member(UserRole.HELPER);
        helper.setPhoneVerified(true);
        helper.setVerificationStatus(VerificationStatus.VERIFIED);
        users.save(helper);
        helperProfiles.save(HelperProfile.builder().user(helper).name("Tom").age(30).bio("Hello")
                .photoUrl("https://photos.example.test/tom.jpg").dateOfBirth(LocalDate.of(1990, 1, 1)).build());
        scores.recalculate(helper.getId());
        assertThat(reload(helper).getTrustScore()).isEqualTo(2.0);

        adminService.deleteUserPhoto(helper.getId());
        assertThat(reload(helper).getTrustScore()).isEqualTo(1.0);

        adminService.rejectVerification(helper.getId());
        assertThat(reload(helper).getTrustScore()).isZero();
        assertThat(scores.getMyScoreBreakdown(helper.getId()).getTotalScore()).isZero();
    }

    @Test
    void removingAFriendshipTakesItsPointsFromBoth() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection friendship = friends(elder, helper);
        scores.recalculateAll(elder.getId(), helper.getId());
        assertThat(reload(helper).getTrustScore()).isEqualTo(7.0);

        adminService.deleteConnection(friendship.getId());

        assertThat(connections.existsById(friendship.getId())).isFalse();
        assertThat(reload(elder).getTrustScore()).isZero();
        assertThat(reload(helper).getTrustScore()).isZero();
    }

    @Test
    void theAdminSeesThePhotoOfSomebodyWithoutAProfile() throws Exception {
        User daughter = member(UserRole.FAMILY);
        daughter.setPhotoUrl("https://photos.example.test/daughter.jpg");
        users.save(daughter);

        List<String> photos = JsonPath.read(asAdmin("/api/admin/users"),
                "$[?(@.id == '" + daughter.getId() + "')].photoUrl");

        assertThat(photos).containsExactly("https://photos.example.test/daughter.jpg");
    }

    @Test
    void everyListInThePanelOpens() throws Exception {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection friendship = friends(elder, helper);
        need(elder, NeedStatus.OPEN);
        messages.save(Message.builder().connection(friendship).sender(helper).content("Hello").build());
        reports.save(Report.builder().reporter(elder).reportedUser(helper).reason("Rude").build());

        for (String list : List.of("users", "verifications", "reports", "reviews", "connections", "needs", "messages")) {
            assertThat(asAdmin("/api/admin/" + list)).as(list).startsWith("[");
        }
    }

    @Test
    void pagesNeverRepeatOrSkipAnybodyWhoArrivedAtTheSameMoment() throws Exception {
        User reporter = member(UserRole.ELDER);
        List<UUID> people = new ArrayList<>();
        List<UUID> filed = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            User one = member(UserRole.HELPER);
            one.setVerificationStatus(VerificationStatus.PENDING);
            people.add(users.save(one).getId());
            filed.add(reports.save(Report.builder().reporter(reporter).reportedUser(one).reason("Rude").build()).getId());
        }
        LocalDateTime soon = LocalDateTime.now().plusYears(1);
        people.forEach(id -> sql.update("update users set created_at = ? where id = ?", soon, id));
        filed.forEach(id -> sql.update("update reports set created_at = ? where id = ?", soon, id));

        try {
            assertThat(threePagesOfThree("users", "id")).containsExactlyElementsOf(newestIdFirst(people));
            assertThat(threePagesOfThree("verifications", "userId")).containsExactlyElementsOf(newestIdFirst(people));
            assertThat(threePagesOfThree("reports", "id")).containsExactlyElementsOf(newestIdFirst(filed));
        } finally {
            people.forEach(id -> sql.update("update users set created_at = now() where id = ?", id));
            filed.forEach(id -> sql.update("update reports set created_at = now() where id = ?", id));
        }
    }

    private List<String> threePagesOfThree(String list, String idField) throws Exception {
        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            seen.addAll(JsonPath.read(asAdmin("/api/admin/" + list + "?size=3&page=" + page), "$[*]." + idField));
        }
        return seen;
    }

    private static List<String> newestIdFirst(List<UUID> ids) {
        return ids.stream().map(UUID::toString).sorted(Comparator.reverseOrder()).toList();
    }

    private String asAdmin(String path) throws Exception {
        User admin = member(UserRole.ADMIN);
        String token = jwtUtil.generateToken(admin.getId().toString(), admin.getEmail(), "ADMIN", 0, true);
        return mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private User member(UserRole role) {
        String name = "ad" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(role).emailVerified(true).build());
    }

    private Connection friends(User elder, User helper) {
        return connections.save(Connection.builder().userA(elder).userB(helper).initiatedBy(helper)
                .status(ConnectionStatus.ACTIVE).currentTrustLevel(TrustLevel.TRUSTED)
                .bankedTrustLevel(TrustLevel.TRUSTED).build());
    }

    private Need need(User elder, NeedStatus status) {
        return needs.save(Need.builder().elder(elder).title("Groceries").category(NeedCategory.ERRANDS)
                .status(status).build());
    }

    private User reload(User user) {
        return users.findById(user.getId()).orElseThrow();
    }
}
