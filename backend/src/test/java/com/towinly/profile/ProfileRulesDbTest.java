package com.towinly.profile;

import com.towinly.auth.security.JwtUtil;
import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.TrustScoreService;
import com.towinly.profile.dto.HelperProfileRequest;
import com.towinly.profile.service.ProfileService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class ProfileRulesDbTest {

    private static final String ADULTS_ONLY = "Towinly is for people aged 18 and over.";

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired JdbcTemplate sql;
    @Autowired UserRepository users;
    @Autowired ProfileService profiles;
    @Autowired TrustScoreService scores;

    @Test
    void nobodyUnderEighteenCanSaveAProfile() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate tooYoung = today.minusYears(18).plusDays(3);
        for (String kind : List.of("elder", "helper")) {
            User me = member(kind.equals("elder") ? UserRole.ELDER : UserRole.HELPER);
            refuses(save(me, kind, "\"age\":17"), ADULTS_ONLY);
            refuses(save(me, kind, "\"age\":18,\"dateOfBirth\":\"" + tooYoung + "\""), ADULTS_ONLY);
            refuses(save(me, kind, "\"age\":11,\"dateOfBirth\":\"" + today.minusYears(11) + "\""), ADULTS_ONLY);
            refuses(save(me, kind, "\"age\":40,\"dateOfBirth\":\"" + today.plusYears(1) + "\""), "Please check the date of birth.");
            save(me, kind, "\"age\":18,\"dateOfBirth\":\"" + today.minusYears(18) + "\"").andExpect(status().isOk());
            save(me, kind, "\"age\":18").andExpect(status().isOk());
        }
    }

    @Test
    void theAgeLimitForHelpersDoesNotApplyToFamily() throws Exception {
        save(member(UserRole.FAMILY), "helper", "\"age\":82").andExpect(status().isOk()).andExpect(jsonPath("$.age", is(82)));
        refuses(save(member(UserRole.FAMILY), "helper", "\"age\":151"), "Please use 150 or less.");
        for (UserRole role : List.of(UserRole.HELPER, UserRole.BOTH)) {
            refuses(save(member(role), "helper", "\"age\":81"), "Please use 80 or less.");
            save(member(role), "helper", "\"age\":80").andExpect(status().isOk());
        }
    }

    @Test
    void somebodyWithTwoProfilesHasOneName() throws Exception {
        User me = member(UserRole.BOTH);
        profileNamed(me, "elder", "Margaret");
        profileNamed(me, "helper", "Maggie");

        assertThat(profiles.getProfile(me.getId()).getName()).isEqualTo("Maggie");
        assertThat(sql.queryForObject("SELECT name FROM elder_profiles WHERE user_id = ?", String.class, me.getId())).isEqualTo("Maggie");
        sql.update("UPDATE elder_profiles SET name = 'Margaret' WHERE user_id = ?", me.getId());
        assertThat(profiles.getProfile(me.getId()).getName()).isEqualTo("Margaret");
    }

    private void profileNamed(User me, String kind, String name) throws Exception {
        save(me, kind, "\"age\":70").andExpect(status().isOk());
        if (kind.equals("elder")) {
            var request = new com.towinly.profile.dto.ElderProfileRequest();
            request.setName(name);
            request.setAge(70);
            profiles.createOrUpdateElderProfile(me.getId(), request);
        } else {
            var request = new com.towinly.profile.dto.HelperProfileRequest();
            request.setName(name);
            request.setAge(70);
            profiles.createOrUpdateHelperProfile(me.getId(), request);
        }
    }

    @Test
    void oneEntryInAListHasAtMostAHundredLetters() throws Exception {
        String picture = "\uD83C\uDF38";
        for (String field : List.of("elder interests", "elder languages", "helper skillsOffered", "helper languages",
                "helper availabilityDays", "helper availabilityTimes", "helper hobbies")) {
            String kind = field.split(" ")[0];
            String list = field.split(" ")[1];
            User me = member(kind.equals("elder") ? UserRole.ELDER : UserRole.HELPER);
            refuses(save(me, kind, "\"age\":60,\"" + list + "\":[\"tea\",\"" + "x".repeat(101) + "\"]"),
                    "Please use 100 characters or fewer.");
            save(me, kind, "\"age\":60,\"" + list + "\":[\"" + "x".repeat(100) + "\",\"" + picture.repeat(100) + "\"]")
                    .andExpect(status().isOk());
        }
    }

    @Test
    void longEntriesAlreadyStoredAreShortenedSoTheirOwnersCanStillSave() throws Exception {
        String shorten = new String(new org.springframework.core.io.ClassPathResource(
                "db/migration/V75__shorten_long_profile_list_entries.sql").getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        User untouched = member(UserRole.HELPER);
        save(elder, "elder", "\"age\":70");
        save(helper, "helper", "\"age\":40");
        save(untouched, "helper", "\"age\":40,\"hobbies\":[\"tea\",\"chess\"]");
        String flowers = "\uD83C\uDF38".repeat(150);
        for (String column : List.of("interests", "languages")) {
            sql.update("UPDATE elder_profiles SET " + column + " = ARRAY['tea', ?, NULL, 'chess'] WHERE user_id = ?", flowers, elder.getId());
        }
        List<String> helperLists = List.of("skills_offered", "languages", "availability_days", "availability_times", "hobbies");
        for (String column : helperLists) {
            sql.update("UPDATE helper_profiles SET " + column + " = ARRAY[?, 'tea'] WHERE user_id = ?", "x".repeat(5000), helper.getId());
        }
        String before = row(untouched);

        sql.execute(shorten);

        for (String column : List.of("interests", "languages")) {
            assertThat(list("elder_profiles", column, elder)).containsExactly("tea", "\uD83C\uDF38".repeat(100), null, "chess");
        }
        for (String column : helperLists) {
            assertThat(list("helper_profiles", column, helper)).containsExactly("x".repeat(100), "tea");
        }
        assertThat(row(untouched)).isEqualTo(before);
        save(elder, "elder", "\"age\":70,\"interests\":[\"" + list("elder_profiles", "interests", elder)[1] + "\"]").andExpect(status().isOk());
    }

    @Test
    void onlyTheOwnerLearnsThatAnIdCheckIsWaitingOrRefused() throws Exception {
        User owner = member(UserRole.HELPER);
        User other = member(UserRole.ELDER);
        for (VerificationStatus state : VerificationStatus.values()) {
            sql.update("UPDATE users SET verification_status = ?::verification_status WHERE id = ?", state.name(), owner.getId());
            boolean verified = state == VerificationStatus.VERIFIED;

            read(owner, "me").andExpect(jsonPath("$.verificationStatus", is(state.name())))
                    .andExpect(jsonPath("$.idVerified", is(verified)));
            read(other, owner.getId().toString()).andExpect(jsonPath("$.verificationStatus", is(verified ? "VERIFIED" : "NONE")))
                    .andExpect(jsonPath("$.idVerified", is(verified)));
        }
    }

    @Test
    void theAgeOthersSeeChangesOnTheBirthday() throws Exception {
        User helper = member(UserRole.HELPER);
        User elder = member(UserRole.ELDER);
        save(helper, "helper", "\"age\":40");
        save(elder, "elder", "\"age\":70");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        sql.update("UPDATE users SET date_of_birth = ? WHERE id = ?", today.minusYears(41), helper.getId());
        sql.update("UPDATE users SET date_of_birth = ? WHERE id = ?", today.minusYears(71), elder.getId());

        read(elder, helper.getId().toString()).andExpect(jsonPath("$.age", is(41)));
        read(helper, elder.getId().toString()).andExpect(jsonPath("$.age", is(71)));
    }

    @Test
    void theScoreOthersSeeFollowsThePhotoAndThePhone() {
        User helper = member(UserRole.HELPER);
        HelperProfileRequest form = new HelperProfileRequest();
        form.setName("Tom");
        form.setAge(40);
        form.setBio("Hello");
        form.setDateOfBirth(LocalDate.of(1986, 1, 2));
        profiles.createOrUpdateHelperProfile(helper.getId(), form);
        assertThat(shownScore(helper)).isZero();

        profiles.updatePhotoUrl(helper.getId(), "https://pictures.example/" + UUID.randomUUID());
        assertThat(shownScore(helper)).isEqualTo(1).isEqualTo(ownScore(helper));

        sql.update("UPDATE users SET phone_verified = true, verification_status = 'VERIFIED' WHERE id = ?", helper.getId());
        scores.recalculate(helper.getId());
        assertThat(shownScore(helper)).isEqualTo(2);

        String digits = String.format("416%07d", java.util.concurrent.ThreadLocalRandom.current().nextInt(2_000_000, 9_999_999));
        assertThat(profiles.updatePhone(helper.getId(), "+1" + digits).getTrustScore()).isEqualTo(1);
        assertThat(shownScore(helper)).isEqualTo(1).isEqualTo(ownScore(helper));
    }

    private int shownScore(User of) {
        return profiles.getProfile(of.getId(), null).getTrustScore();
    }

    private int ownScore(User of) {
        return (int) Math.round(scores.getMyScoreBreakdown(of.getId()).getTotalScore());
    }

    private static void refuses(ResultActions answer, String sentence) throws Exception {
        answer.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", is(sentence)));
    }

    private ResultActions save(User who, String kind, String fields) throws Exception {
        return mvc.perform(put("/api/profile/" + kind).header("Authorization", signedIn(who))
                .contentType("application/json").characterEncoding("UTF-8").content("{\"name\":\"Rose\"," + fields + "}"));
    }

    private ResultActions read(User who, String whose) throws Exception {
        return mvc.perform(get("/api/profile/" + whose).header("Authorization", signedIn(who))).andExpect(status().isOk());
    }

    private String[] list(String table, String column, User of) {
        return sql.queryForObject("SELECT " + column + " FROM " + table + " WHERE user_id = ?",
                (row, n) -> (String[]) row.getArray(1).getArray(), of.getId());
    }

    private String row(User of) {
        return sql.queryForObject("SELECT p::text || p.xmin::text FROM helper_profiles p WHERE user_id = ?", String.class, of.getId());
    }

    private String signedIn(User who) {
        return "Bearer " + jwtUtil.generateToken(who.getId().toString(), who.getEmail(),
                who.getRole().name(), who.getTokenVersion(), true);
    }

    private User member(UserRole role) {
        String name = "rule" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name).passwordHash("x")
                .role(role).emailVerified(true).build());
    }
}
