package com.towinly.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.auth.security.JwtUtil;
import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.StoredFileCleanUp;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The copy of a person's data and the deletion of an account, with something in every table that holds a person. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class AccountDataDbTest {

    /** Rows of other people that keep the name the person had. They hold no id of the person. */
    private static final Set<String> KEEPS_A_NAME = Set.of(
            // Margaret's own record of who held a key to her Sealed box.
            "passon_opens",
            // "Family of Margaret", the note on the chat between her daughter and her helper.
            "connections");

    @MockitoBean S3Client fileStore;
    @MockitoBean com.towinly.notification.service.ExpoPushService push;
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired JdbcTemplate sql;
    @Autowired UserRepository users;
    @Autowired AccountService accountService;
    @Autowired CacheManager caches;
    @Autowired StoredFileCleanUp storedFiles;
    @Autowired EntityManagerFactory entityManagers;
    @Autowired ObjectMapper json;
    @Value("${aws.s3.bucket:towin-photos}") String bucket;

    private User elder;
    private User helper;
    private User family;
    private User otherElder;
    private User otherHelper;
    private UUID friendship;
    private UUID familyChat;

    @BeforeEach
    void everybodyHasSomethingEverywhere() {
        elder = member(UserRole.ELDER, "Margaret");
        helper = member(UserRole.HELPER, "Dan");
        family = member(UserRole.FAMILY, "Sarah");
        otherElder = member(UserRole.ELDER, "Rose");
        otherHelper = member(UserRole.HELPER, "Tom");

        friendship = connection(elder, helper, "SOCIAL", "hello from " + word(elder));
        connection(otherElder, helper, "SOCIAL", "hi");
        connection(elder, otherHelper, "SOCIAL", "hi");
        connection(otherElder, otherHelper, "SOCIAL", "hi");
        familyChat = connection(family, helper, "FAMILY", "Family of " + word(elder));

        for (User person : List.of(elder, helper, family, otherElder, otherHelper)) ownThings(person);
        for (User owner : List.of(elder, otherElder)) elderThings(owner);
        for (User h : List.of(helper, otherHelper)) {
            for (User e : List.of(elder, otherElder)) {
                sql.update("INSERT INTO need_applications (need_id, helper_id, message) "
                        + "SELECT id, ?, ? FROM needs WHERE elder_id = ?", h.getId(), "offer of " + word(h), e.getId());
                review(e, h, "review by " + word(e), false);
                review(h, e, "review by " + word(h), false);
                report(e, h, "report by " + word(e));
            }
        }
        review(helper, elder, "secret safety note", true);
        report(helper, elder, "secret report");
        familyThings(elder, family);
        familyThings(otherElder, family);
    }

    @Test
    void theCopyHoldsWhatThePersonWroteAndTheNamesOfTheOthers() throws Exception {
        JsonNode copy = copyOf(elder);

        assertThat(copy.fieldNames().next()).isEqualTo("aboutThisFile");
        JsonNode account = copy.get("account");
        assertThat(account.get("fullName").asText()).isEqualTo(word(elder));
        assertThat(account.get("town").asText()).isEqualTo("Toronto");
        assertThat(account.get("latitude").asDouble()).isEqualTo(43.66);
        assertThat(account.get("idDocumentOnFile").asBoolean()).isTrue();
        assertThat(account.toString()).doesNotContain("documents/");
        assertThat(copy.at("/elderProfile/photoLink").asText()).contains("X-Amz-Expires=604800");
        assertThat(copy.at("/elderProfile/lookingFor").asText()).isEqualTo("BOTH");

        assertThat(texts(copy, "connections", "person")).containsExactlyInAnyOrder(word(helper), word(otherHelper));
        assertThat(texts(copy, "messagesYouSent", "message")).containsExactly("message by " + word(elder),
                "message by " + word(elder), "written by family");
        assertThat(texts(copy, "messagesYouSent", "to")).contains(word(helper), word(otherHelper));
        assertThat(copy.at("/messagesYouSent/2/writtenForYouBy").asText()).isEqualTo(word(family));
        assertThat(texts(copy, "trustSteps", "yourNote")).contains("step by " + word(elder));
        assertThat(texts(copy, "reviewsGiven", "about")).containsExactlyInAnyOrder(word(helper), word(otherHelper));
        assertThat(texts(copy, "peopleYouBlocked", "person")).containsExactly(word(otherElder));
        assertThat(texts(copy, "reportsYouSent", "reason")).containsOnly("report by " + word(elder));
        assertThat(texts(copy, "reunions", "institution")).containsExactly("school of " + word(elder));
        assertThat(copy.at("/reunions/0/guests/0").asText())
                .isEqualTo("guest of " + word(elder) + "; +15550100; walks slowly; remembered");
        assertThat(texts(copy, "passOnItems", "body")).containsOnly("letter by " + word(elder));
        assertThat(texts(copy, "passOnItems", "audiencePerson")).containsExactly(word(family));
        assertThat(texts(copy, "familyLinks", "familyMember")).containsExactly(word(family));
        assertThat(texts(copy, "sealedBoxKeyholders", "keyholder")).containsExactly(word(family));
        assertThat(copy.at("/dailyCheckIn/longestStreak").asInt()).isEqualTo(9);

        JsonNode hers = copyOf(helper);
        assertThat(texts(hers, "offersYouMade", "message")).containsOnly("offer of " + word(helper));
        assertThat(texts(hers, "offersYouMade", "person")).containsExactlyInAnyOrder(word(elder), word(otherElder));

        JsonNode daughters = copyOf(family);
        assertThat(texts(daughters, "reunionsYouPlan", "person"))
                .containsExactlyInAnyOrder(word(elder), word(otherElder));
        assertThat(texts(daughters, "familyFriends", "yourChoice")).containsExactly("PAUSED");
    }

    @Test
    void theCopyLeavesOutWhatOthersSaidInPrivateAndEverySecret() throws Exception {
        String copy = copyOf(elder).toString();

        assertThat(copy).doesNotContain("secret safety note", "secret report", "message by " + word(helper),
                "offer of " + word(helper), "step by " + word(helper), "letter by " + word(otherElder),
                "scrambled-password", "reset-token", "123456", "ExponentPushToken", "guest of " + word(otherElder));
        assertThat(texts(copyOf(otherElder), "peopleYouBlocked", "person")).isEmpty();
        assertThat(copyOf(otherElder).toString()).doesNotContain(word(elder));
        assertThat(copyOf(family).toString()).doesNotContain("written by family", "guest of ");
    }

    @Test
    void aLongHistoryIsReadWithTheSameNumberOfQueries() throws Exception {
        Statistics counted = entityManagers.unwrap(SessionFactory.class).getStatistics();
        counted.setStatisticsEnabled(true);
        long before = queriesFor(elder, counted);

        sql.update("INSERT INTO messages (connection_id, sender_id, content) "
                + "SELECT ?, ?, 'long ' || n FROM generate_series(1, 2000) n", friendship, elder.getId());
        for (int i = 0; i < 12; i++) {
            User friend = member(UserRole.HELPER, "Friend");
            ownThings(friend);
            connection(elder, friend, "SOCIAL", "hi");
            review(friend, elder, "nice", false);
            report(elder, friend, "late");
            block(elder, friend);
        }
        long after = queriesFor(elder, counted);
        counted.setStatisticsEnabled(false);

        assertThat(after).isEqualTo(before);
        JsonNode copy = copyOf(elder);
        assertThat(texts(copy, "messagesYouSent", "message")).hasSize(2000 + 3 + 12);
        assertThat(texts(copy, "connections", "person")).hasSize(14).doesNotContain("null");
    }

    @ParameterizedTest
    @ValueSource(strings = {"elder", "helper", "family"})
    void deletingAnAccountLeavesNothingOfThePersonAndEverythingOfTheOthers(String who) throws Exception {
        User leaving = Map.of("elder", elder, "helper", helper, "family", family).get(who);
        Set<String> theirs = new HashSet<>(List.of(leaving.getId().toString()));
        theirs.addAll(idsOf("connections", "user_a = ? OR user_b = ?", leaving, 2));
        theirs.addAll(idsOf("needs", "elder_id = ?", leaving, 1));
        theirs.addAll(idsOf("reunions", "elder_id = ?", leaving, 1));
        theirs.addAll(idsOf("passon_sealed_items", "owner_id = ?", leaving, 1));
        Map<String, List<String>> othersBefore = rowsOfTheOthers(theirs);
        assertThat(othersBefore.values().stream().mapToInt(List::size).sum()).isGreaterThan(60);

        mvc.perform(delete("/api/account").header("Authorization", bearer(leaving))).andExpect(status().isNoContent());

        for (String table : tables()) {
            assertThat(rowsWith(table, leaving.getId().toString())).as(table + " still has the id").isEmpty();
            assertThat(rowsWith(table, leaving.getEmail())).as(table + " still has the address").isEmpty();
            if (!KEEPS_A_NAME.contains(table)) {
                assertThat(rowsWith(table, word(leaving))).as(table + " still has their words").isEmpty();
            }
        }
        Map<String, List<String>> othersAfter = rowsOfTheOthers(theirs);
        othersBefore.forEach((table, rows) ->
                assertThat(othersAfter.get(table)).as(table + " of the others").containsAll(rows));
        assertThat(copyOf(otherElder).get("needsPosted")).hasSize(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void filesTheStoreRefusesDuringADeletionAreDeletedLater() throws InterruptedException {
        when(fileStore.deleteObject(any(Consumer.class))).thenThrow(new IllegalStateException("503 slow down"));

        accountService.deleteOwnAccount(elder.getId());

        String id = elder.getId().toString();
        for (int i = 0; i < 300 && rowsWith("files_to_delete", id).size() < 2; i++) Thread.sleep(10);
        assertThat(rowsWith("files_to_delete", id)).hasSize(2)
                .anyMatch(row -> row.contains("documents/")).anyMatch(row -> row.contains("photos/"));

        doReturn(null).when(fileStore).deleteObject(any(Consumer.class));
        storedFiles.tryAgain();
        assertThat(rowsWith("files_to_delete", id)).isEmpty();
    }

    @Test
    void aLetterToThePersonAndAReunionTheyPlannedStayWithTheirOwner() {
        accountService.deleteOwnAccount(family.getId());

        assertThat(sql.queryForList("SELECT audience_user_id FROM passon_items WHERE owner_id = ?", elder.getId()))
                .hasSize(1).allSatisfy(row -> assertThat(row.get("audience_user_id")).isNull());
        assertThat(sql.queryForList("SELECT organiser_id FROM reunions WHERE elder_id = ?", elder.getId()))
                .hasSize(1).allSatisfy(row -> assertThat(row.get("organiser_id")).isNull());
        assertThat(sql.queryForList("SELECT acted_by_user_id FROM messages WHERE content = 'written by family' "
                + "AND sender_id = ?", elder.getId()))
                .hasSize(1).allSatisfy(row -> assertThat(row.get("acted_by_user_id")).isNull());
    }

    @Test
    void deletingTheAccountAlsoDeletesASignUpThatWaitsForTheSameAddress() {
        waitingSignUp(helper.getEmail().toUpperCase());
        waitingSignUp(helper.getEmail());
        String somebodyElse = "wait" + System.nanoTime() + "@example.test";
        waitingSignUp(somebodyElse);

        accountService.deleteOwnAccount(helper.getId());

        assertThat(rowsWith("pending_registrations", helper.getUsername())).isEmpty();
        assertThat(rowsWith("pending_registrations", somebodyElse)).hasSize(1);
    }

    @Test
    void aDeletedPersonIsGoneFromTheListsOthersWereShown() {
        fillDiscoveryCaches();
        accountService.deleteOwnAccount(helper.getId());
        assertDiscoveryCachesAreEmpty();

        fillDiscoveryCaches();
        accountService.purgeUserData(otherHelper.getId());
        assertDiscoveryCachesAreEmpty();
    }

    private void fillDiscoveryCaches() {
        caches.getCache("discovery-elders").put("viewer", List.of());
        caches.getCache("discovery-helpers").put("viewer", List.of());
    }

    private void assertDiscoveryCachesAreEmpty() {
        assertThat(caches.getCache("discovery-elders").get("viewer")).isNull();
        assertThat(caches.getCache("discovery-helpers").get("viewer")).isNull();
    }

    private void ownThings(User person) {
        UUID id = person.getId();
        String word = word(person);
        sql.update("UPDATE users SET city = 'Toronto', location_lat = 43.66, location_lng = -79.38, "
                + "password_hash = 'scrambled-password', password_reset_token = ?, phone_otp = '123456', "
                + "id_document_url = ? WHERE id = ?", "reset-token" + id, file("documents", id), id);
        String profile = person.getRole() == UserRole.ELDER ? "elder_profiles" : "helper_profiles";
        if (person.getRole() == UserRole.FAMILY) {
            sql.update("UPDATE users SET photo_url = ? WHERE id = ?", file("photos", id), id);
        } else {
            sql.update("INSERT INTO " + profile + " (user_id, name, age, bio, photo_url) VALUES (?, ?, 70, ?, ?)",
                    id, word, "bio of " + word, file("photos", id));
        }
        sql.update("INSERT INTO push_tokens (user_id, token) VALUES (?, ?)", id, "ExponentPushToken" + id);
        sql.update("INSERT INTO user_streaks (user_id, longest_streak) VALUES (?, 9)", id);
        sql.update("INSERT INTO idempotency_keys (user_id, idem_key, request_hash, state) "
                + "VALUES (?, 'k', 'h', 'COMPLETED')", id);
        sql.update("INSERT INTO photo_addresses_before_clean_up (user_id, kept_in, photo_url) VALUES (?, 'users', ?)",
                id, file("photos", id));
        sql.update("INSERT INTO profile_embeddings (user_id, content_hash, embedding) VALUES (?, ?, CAST(? AS vector))",
                id, "hash " + word, vector());
        waitingSignUp(person.getEmail());
    }

    private void elderThings(User owner) {
        UUID id = owner.getId();
        String word = word(owner);
        sql.update("INSERT INTO needs (elder_id, title, category, acted_by_user_id) VALUES (?, ?, 'ERRANDS', ?)",
                id, "request of " + word, family.getId());
        sql.update("INSERT INTO need_embeddings (need_id, content_hash, embedding) "
                + "SELECT id, 'h', CAST(? AS vector) FROM needs WHERE elder_id = ?", vector(), id);
        sql.update("INSERT INTO emergency_contacts (elder_id, name, phone) VALUES (?, ?, '+15550101')",
                id, "contact of " + word);
        sql.update("INSERT INTO family_alerts (elder_id, type, body) VALUES (?, 'SOS', ?)", id, "alert of " + word);
        sql.update("INSERT INTO passon_items (id, owner_id, kind, title, body, audience, audience_user_id, photo_url) "
                + "VALUES (gen_random_uuid(), ?, 'LETTER', 'For you', ?, 'PERSON', ?, ?)",
                id, "letter by " + word, family.getId(), file("photos", id));
        sql.update("INSERT INTO passon_sealed_items (id, owner_id, label_cipher, label_iv, kind_hint, body_cipher, "
                + "body_iv, wrapped_key, byte_size) VALUES (gen_random_uuid(), ?, 'a', 'a', 'MONEY', 'a', 'a', 'a', 1)", id);
        sql.update("INSERT INTO passon_keyholders (id, owner_id, keyholder_id, status) "
                + "VALUES (gen_random_uuid(), ?, ?, 'ACTIVE')", id, family.getId());
        sql.update("INSERT INTO passon_settings (owner_id, approvals_needed, keyholder_target) VALUES (?, 2, 3)", id);
        sql.update("INSERT INTO passon_opens (owner_id, kind, actor_label) VALUES (?, 'KEYHOLDER_ACCEPTED', ?)",
                id, word(family));
        UUID reunion = UUID.randomUUID();
        sql.update("INSERT INTO reunions (id, elder_id, organiser_id, organiser_kind, institution, step) "
                + "VALUES (?, ?, ?, 'FAMILY', ?, 'PLAN')", reunion, id, family.getId(), "school of " + word);
        sql.update("INSERT INTO reunion_guests (id, reunion_id, name, phone, note) "
                + "VALUES (gen_random_uuid(), ?, ?, '+15550100', 'walks slowly')", reunion, "guest of " + word);
        if (owner == elder) {
            block(elder, otherElder);
            sql.update("INSERT INTO messages (connection_id, sender_id, acted_by_user_id, content, channel, created_at) "
                    + "VALUES (?, ?, ?, 'written by family', 'MAIN', NOW() + INTERVAL '1 minute')",
                    friendship, id, family.getId());
            sql.update("INSERT INTO messages (connection_id, sender_id, content, channel) VALUES (?, ?, ?, 'FAMILY_UPDATES')",
                    friendship, family.getId(), "update by " + word(family));
            sql.update("INSERT INTO family_standing_controls (family_user_id, elder_connection_id, state) "
                    + "VALUES (?, ?, 'PAUSED')", family.getId(), friendship);
        }
    }

    private void familyThings(User owner, User member) {
        sql.update("INSERT INTO family_links (elder_id, family_user_id, initiated_by, relationship, status) "
                + "VALUES (?, ?, ?, 'Daughter', 'ACTIVE')", owner.getId(), member.getId(), member.getId());
        sql.update("INSERT INTO family_delegated_powers (elder_id, family_user_id, power) "
                + "VALUES (?, ?, 'ADVANCE_TRUST')", owner.getId(), member.getId());
        sql.update("INSERT INTO family_power_requests (elder_id, family_user_id, power) "
                + "VALUES (?, ?, 'LEAVE_REVIEWS')", owner.getId(), member.getId());
    }

    private UUID connection(User a, User b, String type, String asked) {
        UUID id = UUID.randomUUID();
        sql.update("INSERT INTO connections (id, user_a, user_b, type, status, current_trust_level, initiated_by, "
                + "request_message) VALUES (?, ?, ?, CAST(? AS connection_type), 'ACTIVE', 2, ?, ?)",
                id, a.getId(), b.getId(), type, a.getId(), asked);
        for (User person : List.of(a, b)) {
            sql.update("INSERT INTO messages (connection_id, sender_id, content) VALUES (?, ?, ?)",
                    id, person.getId(), "message by " + word(person));
            sql.update("INSERT INTO trust_progression_log (connection_id, from_level, to_level, confirmed_by, note) "
                    + "VALUES (?, 0, 1, ?, ?)", id, person.getId(), "step by " + word(person));
        }
        return id;
    }

    private void review(User from, User about, String comment, boolean safety) {
        sql.update("INSERT INTO reviews (reviewer_id, reviewee_id, rating, tags, comment, safety_concern) "
                + "VALUES (?, ?, 4, '{kind}', ?, ?)", from.getId(), about.getId(), comment, safety);
    }

    private void report(User from, User about, String reason) {
        sql.update("INSERT INTO reports (reporter_id, reported_user_id, reason) VALUES (?, ?, ?)",
                from.getId(), about.getId(), reason);
    }

    private void block(User from, User who) {
        sql.update("INSERT INTO user_blocks (blocker_user_id, blocked_user_id) VALUES (?, ?)",
                from.getId(), who.getId());
    }

    private void waitingSignUp(String email) {
        sql.update("INSERT INTO pending_registrations (id, username, email, password_hash, role, token, expires_at) "
                + "VALUES (gen_random_uuid(), ?, ?, 'scrambled-password', 'HELPER', ?, NOW())",
                email.toLowerCase().split("@")[0], email, UUID.randomUUID().toString());
    }

    private User member(UserRole role, String name) {
        String handle = "ad" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(handle + "@example.test").username(handle)
                .fullName(name + handle).passwordHash("x").role(role).emailVerified(true).build());
    }

    /** The person's name: no other row of the database holds it. */
    private static String word(User person) {
        return person.getFullName();
    }

    private String file(String folder, UUID id) {
        return "https://" + bucket + ".s3.us-east-1.amazonaws.com/" + folder + "/" + id + "/a.jpg";
    }

    private static String vector() {
        return IntStream.range(0, 1536).mapToObj(i -> "0.1").collect(Collectors.joining(",", "[", "]"));
    }

    private String bearer(User user) {
        return "Bearer " + jwtUtil.generateToken(user.getId().toString(), user.getEmail(), user.getRole().name(),
                users.findById(user.getId()).orElseThrow().getTokenVersion());
    }

    private JsonNode copyOf(User person) throws Exception {
        return json.readTree(mvc.perform(get("/api/account/export").header("Authorization", bearer(person)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private long queriesFor(User person, Statistics counted) {
        counted.clear();
        accountService.exportUserData(person.getId());
        return counted.getPrepareStatementCount();
    }

    private static List<String> texts(JsonNode copy, String section, String field) {
        List<String> found = new ArrayList<>();
        copy.get(section).forEach(entry -> {
            if (entry.has(field)) found.add(entry.get(field).asText());
        });
        return found;
    }

    private List<String> tables() {
        return sql.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' "
                + "AND table_type = 'BASE TABLE'", String.class);
    }

    private List<String> rowsWith(String table, String text) {
        return sql.queryForList("SELECT CAST(t AS text) FROM " + table + " t WHERE CAST(t AS text) ILIKE ?",
                String.class, "%" + text + "%");
    }

    private Set<String> idsOf(String table, String where, User person, int times) {
        Object[] ids = new Object[times];
        Arrays.fill(ids, person.getId());
        return sql.queryForList("SELECT id FROM " + table + " WHERE " + where, UUID.class, ids)
                .stream().map(UUID::toString).collect(Collectors.toSet());
    }

    /** Every row of the other four that does not depend on the person who leaves. Scores and open requests may change. */
    private Map<String, List<String>> rowsOfTheOthers(Set<String> theirs) {
        List<UUID> people = new ArrayList<>();
        for (User person : List.of(elder, helper, family, otherElder, otherHelper)) people.add(person.getId());
        Set<String> marks = people.stream().map(UUID::toString).collect(Collectors.toSet());
        String in = "(" + marks.stream().map(id -> "'" + id + "'").collect(Collectors.joining(",")) + ")";
        for (String owned : List.of("connections WHERE user_a", "needs WHERE elder_id", "reunions WHERE elder_id")) {
            marks.addAll(sql.queryForList("SELECT CAST(id AS text) FROM " + owned + " IN " + in, String.class));
        }
        String anyMark = String.join("|", marks);
        Map<String, List<String>> rows = new HashMap<>();
        for (String table : tables()) {
            rows.put(table, sql.queryForList("SELECT CAST(t AS text) FROM " + table + " t WHERE CAST(t AS text) ~ ?",
                            String.class, anyMark).stream()
                    .filter(row -> theirs.stream().noneMatch(row::contains))
                    .map(row -> Set.of("users", "needs", "need_applications").contains(table)
                            ? row.substring(0, 37) : row)
                    .toList());
        }
        return rows;
    }
}
