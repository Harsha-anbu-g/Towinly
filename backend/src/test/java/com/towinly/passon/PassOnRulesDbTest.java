package com.towinly.passon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.auth.security.JwtUtil;
import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.passon.dto.KeyholderResponse;
import com.towinly.passon.service.KeyholderService;
import com.towinly.passon.service.SealedBoxService;
import com.towinly.profile.entity.ElderProfile;
import com.towinly.profile.repository.ElderProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** The rules of What I pass on that only show with real rows, real locks and the whole request. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class PassOnRulesDbTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PASSWORD = "Right-Password-1";

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired JdbcTemplate sql;
    @Autowired TransactionTemplate transactions;
    @Autowired PasswordEncoder encoder;
    @Autowired UserRepository users;
    @Autowired FamilyLinkRepository familyLinks;
    @Autowired ElderProfileRepository elderProfiles;
    @Autowired BlockService blocks;
    @Autowired KeyholderService keys;
    @Autowired SealedBoxService box;
    @Autowired com.towinly.account.AccountService accounts;

    private User margaret;
    private User sarah;
    private User david;
    private User ruth;
    private User tom;

    @BeforeEach
    void setUp() {
        margaret = member(UserRole.ELDER);
        elderProfiles.save(ElderProfile.builder().user(margaret).name("Margaret Hill").age(72).build());
        sarah = relative();
        david = relative();
        ruth = relative();
        tom = relative();
    }

    @Test
    void somebodyLeftOutWhenTheBoxIsChangedLosesTheirKeyQuietly() {
        arm(sarah, david, ruth, tom);
        sayYes(sarah);
        sayYes(tom);
        int alertsBefore = alerts().size();
        int recordBefore = record().size();

        arm(sarah, david, ruth);

        assertThat(statusOf(tom)).isEqualTo("REMOVED");
        assertThat(statusOf(sarah)).isEqualTo("ACTIVE");
        assertThat(statusOf(david)).isEqualTo("INVITED");
        assertThat(keys.activeCount(margaret.getId())).isEqualTo(1);
        assertThat(alerts().subList(alertsBefore, alerts().size())).hasSize(1)
                .allSatisfy(body -> assertThat(body).contains("has set up a Sealed box"));
        assertThat(record()).hasSize(recordBefore + 1);
    }

    @Test
    void somebodyLeftOutIsNoLongerAsked() {
        arm(sarah, david, ruth, tom);

        arm(sarah, david, ruth);

        assertThat(asksOf(tom)).isEmpty();
        assertThat(asksOf(ruth)).hasSize(1);
    }

    @Test
    void onePersonCanBeSwappedForAnotherInOneGo() {
        User extra = relative();
        arm(sarah, david, ruth, tom, extra);

        arm(sarah, david, extra);

        assertThat(statusOf(tom)).isEqualTo("REMOVED");
        assertThat(statusOf(ruth)).isEqualTo("REMOVED");
        arm(sarah, david, ruth);
        assertThat(statusOf(ruth)).isEqualTo("INVITED");
        assertThat(statusOf(extra)).isEqualTo("REMOVED");
    }

    @Test
    void aRefusedChangeTakesNobodysKeyBack() {
        arm(sarah, david, ruth, tom);
        User stranger = member(UserRole.FAMILY);

        assertThat(armCall(sarah, david, stranger).status()).isEqualTo(400);

        assertThat(statusOf(ruth)).isEqualTo("INVITED");
        assertThat(statusOf(tom)).isEqualTo("INVITED");
    }

    @Test
    void aKeyDoesNotCountWhileEitherHasBlockedTheOtherAndCountsAgainAfterwards() {
        arm(sarah, david, ruth);
        sayYes(sarah);
        sayYes(david);

        blocks.block(margaret.getId(), sarah.getId());
        blocks.block(david.getId(), margaret.getId());

        assertThat(keys.activeCount(margaret.getId())).isZero();
        assertThat(keys.mine(margaret.getId())).noneMatch(KeyholderResponse::countsToward);
        assertThat(statusOf(sarah)).isEqualTo("ACTIVE");

        blocks.unblock(margaret.getId(), sarah.getId());
        blocks.unblock(david.getId(), margaret.getId());

        assertThat(keys.activeCount(margaret.getId())).isEqualTo(2);
    }

    @Test
    void aHiddenPersonCanSayNoButNotYesAndIsNotTold() {
        arm(sarah, david, ruth);
        UUID ask = rowOf(sarah);
        blocks.block(margaret.getId(), sarah.getId());

        assertThat(asksOf(sarah)).isEmpty();
        Reply yes = answer(sarah, ask, true);
        assertThat(yes.status()).isEqualTo(409);
        assertThat(yes.json().get("message").asText()).isEqualTo(BlockService.NOT_AVAILABLE);
        assertThat(statusOf(sarah)).isEqualTo("INVITED");

        blocks.unblock(margaret.getId(), sarah.getId());
        assertThat(asksOf(sarah)).hasSize(1);

        blocks.block(sarah.getId(), margaret.getId());
        assertThat(answer(sarah, ask, false).status()).isEqualTo(204);
        assertThat(statusOf(sarah)).isEqualTo("DECLINED");
    }

    @Test
    void aHiddenPersonCannotBeAsked() {
        blocks.block(sarah.getId(), margaret.getId());

        Reply one = call(margaret, "POST", "/api/passon/keyholders", Map.of("personId", sarah.getId()));
        Reply all = armCall(sarah, david, ruth);

        assertThat(one.status()).isEqualTo(409);
        assertThat(one.json().get("message").asText()).isEqualTo(BlockService.NOT_AVAILABLE);
        assertThat(all.status()).isEqualTo(409);
        assertThat(keys.mine(margaret.getId())).isEmpty();
    }

    @Test
    void aPersonSeesTheKeysTheyHoldAndCanGiveOneBack() {
        arm(sarah, david, ruth);
        assertThat(heldBy(sarah)).isEmpty();
        sayYes(sarah);

        JsonNode held = heldBy(sarah);

        assertThat(held).hasSize(1);
        assertThat(held.get(0).get("id").asText()).isEqualTo(rowOf(sarah).toString());
        assertThat(held.get(0).get("ownerName").asText()).isEqualTo("Margaret Hill");
        assertThat(held.get(0).get("since").asText()).isNotBlank();
        assertThat(asksOf(sarah)).isEmpty();
        assertThat(heldBy(david)).isEmpty();

        assertThat(call(sarah, "POST", "/api/passon/keyholders/" + rowOf(sarah) + "/resign", null).status())
                .isEqualTo(204);

        assertThat(heldBy(sarah)).isEmpty();
        assertThat(statusOf(sarah)).isEqualTo("RESIGNED");
        assertThat(record()).last().asString().endsWith("is no longer holding a key.");
    }

    @Test
    void aHeldKeyIsNotShownWhileTheTwoAreHiddenFromEachOther() {
        arm(sarah, david, ruth);
        sayYes(sarah);

        blocks.block(margaret.getId(), sarah.getId());

        assertThat(heldBy(sarah)).isEmpty();
    }

    @Test
    void aLetterThatGoesToSomebodyElseHasNotBeenReadYet() {
        String id = call(margaret, "POST", "/api/passon/items", letterTo(sarah)).json().get("id").asText();
        call(sarah, "GET", "/api/passon/from/" + margaret.getId(), null);
        sql.update("UPDATE passon_items SET first_read_at = ? WHERE id = ?::uuid",
                LocalDateTime.of(2026, 6, 3, 10, 0), id);

        JsonNode sameReader = call(margaret, "PUT", "/api/passon/items/" + id, letterTo(sarah)).json();
        assertThat(sameReader.get("firstReadAt").asText()).startsWith("2026-06-03");

        JsonNode moved = call(margaret, "PUT", "/api/passon/items/" + id, letterTo(david)).json();
        assertThat(moved.get("firstReadAt").isNull()).isTrue();

        call(david, "GET", "/api/passon/from/" + margaret.getId(), null);
        LocalDateTime readByDavid = sql.queryForObject(
                "SELECT first_read_at FROM passon_items WHERE id = ?::uuid", LocalDateTime.class, id);
        assertThat(readByDavid).isAfter(LocalDateTime.now().minusMinutes(5));
    }

    @Test
    void theFamilyAndTheSavedSheetReadTheNameOnHerProfile() {
        arm(sarah, david, ruth);

        assertThat(alerts()).isNotEmpty().allSatisfy(body -> assertThat(body).startsWith("Margaret Hill "));
        assertThat(call(margaret, "GET", "/api/passon/sheet", null).json().get("ownerName").asText())
                .isEqualTo("Margaret Hill");
    }

    @Test
    void guessesSentAtTheSameMomentAreCountedOneByOne() throws Exception {
        UUID item = UUID.fromString(call(margaret, "POST", "/api/passon/sealed",
                Map.of("label", "Bank", "body", "123", "kindHint", "PAPERS")).json().get("id").asText());
        AtomicInteger compared = new AtomicInteger();
        for (int i = 0; i < 4; i++) guess(item, compared);

        int together = 8;
        ExecutorService pool = Executors.newFixedThreadPool(together);
        CyclicBarrier start = new CyclicBarrier(together);
        List<Future<?>> guesses = new ArrayList<>();
        for (int i = 0; i < together; i++) {
            guesses.add(pool.submit(() -> {
                start.await();
                guess(item, compared);
                return null;
            }));
        }
        for (Future<?> one : guesses) one.get();
        pool.shutdown();

        assertThat(compared).hasValue(5);
    }

    @Test
    void aYesThatArrivesWhileSheUndoesTheSetupIsRefused() throws Exception {
        arm(sarah, david, ruth);
        UUID ask = rowOf(sarah);

        whileUnsaved(() -> box.undoSetup(margaret.getId()), () ->
                assertThatThrownBy(() -> keys.respond(sarah.getId(), ask, true))
                        .hasMessage("That has already been answered."));

        assertThat(statusOf(sarah)).isEqualTo("REMOVED");
    }

    @Test
    void aKeyTakenBackWhileThePersonStepsBackKeepsTheFirstAnswer() throws Exception {
        arm(sarah, david, ruth);
        sayYes(sarah);
        sayYes(david);

        whileUnsaved(() -> keys.resign(sarah.getId(), rowOf(sarah)), () ->
                assertThatThrownBy(() -> keys.remove(margaret.getId(), rowOf(sarah)))
                        .hasMessage("That person is not holding a key any more."));
        whileUnsaved(() -> keys.remove(margaret.getId(), rowOf(david)), () ->
                assertThatThrownBy(() -> keys.resign(david.getId(), rowOf(david)))
                        .hasMessage("You are not holding a key for that person."));

        assertThat(statusOf(sarah)).isEqualTo("RESIGNED");
        assertThat(statusOf(david)).isEqualTo("REMOVED");
    }

    // ---- helpers ----

    @Test
    void aBoxCannotBeSetUpAgainWithSomebodyHiddenFromHer() {
        arm(sarah, david, ruth);
        blocks.block(margaret.getId(), sarah.getId());

        assertThat(armCall(sarah, david, ruth).status()).isEqualTo(409);
        assertThat(armCall(david, ruth, tom).status()).isEqualTo(204);
    }

    @Test
    void aKeyholderWhoClosesTheirAccountLeavesALineInHerRecord() {
        arm(sarah, david, ruth);
        sayYes(sarah);
        int before = record().size();

        accounts.purgeUserData(sarah.getId());

        assertThat(record()).hasSize(before + 1);
        assertThat(record().getLast()).contains("no longer holding a key");
    }

    @Test
    void herPageIsRefusedAcrossABlockWithoutNamingHer() {
        assertThat(call(sarah, "GET", "/api/passon/from/" + margaret.getId(), null).status()).isEqualTo(200);
        blocks.block(margaret.getId(), sarah.getId());

        Reply refused = call(sarah, "GET", "/api/passon/from/" + margaret.getId(), null);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body()).doesNotContain("Margaret Hill");
    }

    private void whileUnsaved(Runnable first, Runnable second) throws Exception {
        CountDownLatch written = new CountDownLatch(1);
        ExecutorService other = Executors.newSingleThreadExecutor();
        Future<?> holding = other.submit(() -> transactions.executeWithoutResult(tx -> {
            first.run();
            familyLinks.flush();
            written.countDown();
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        written.await();
        second.run();
        holding.get();
        other.shutdown();
    }

    private void guess(UUID item, AtomicInteger compared) {
        try {
            box.reveal(margaret.getId(), item, "wrong");
        } catch (RuntimeException refused) {
            if (refused.getMessage().startsWith("That password was not right")) compared.incrementAndGet();
        }
    }

    private void arm(User... people) {
        assertThat(armCall(people).status()).isEqualTo(204);
    }

    private Reply armCall(User... people) {
        return call(margaret, "POST", "/api/passon/arm", Map.of(
                "personIds", Arrays.stream(people).map(User::getId).toList(),
                "approvalsNeeded", 2,
                "notAWillAck", SealedBoxService.NOT_A_WILL_ACK,
                "keyTruthAck", SealedBoxService.KEY_TRUTH_ACK));
    }

    private void sayYes(User person) {
        assertThat(answer(person, rowOf(person), true).status()).isEqualTo(204);
    }

    private Reply answer(User person, UUID row, boolean accept) {
        return call(person, "POST", "/api/passon/keyholders/" + row + "/respond", Map.of("accept", accept));
    }

    private JsonNode asksOf(User person) {
        return call(person, "GET", "/api/passon/keyholders/asked-of-me", null).json();
    }

    private JsonNode heldBy(User person) {
        return call(person, "GET", "/api/passon/keyholders/held-by-me", null).json();
    }

    private UUID rowOf(User person) {
        return sql.queryForObject("SELECT id FROM passon_keyholders WHERE owner_id = ? AND keyholder_id = ?",
                UUID.class, margaret.getId(), person.getId());
    }

    private String statusOf(User person) {
        return sql.queryForObject("SELECT status FROM passon_keyholders WHERE id = ?", String.class, rowOf(person));
    }

    private List<String> alerts() {
        return sql.queryForList("SELECT body FROM family_alerts WHERE elder_id = ? ORDER BY created_at",
                String.class, margaret.getId());
    }

    private List<String> record() {
        return sql.queryForList("SELECT note FROM passon_opens WHERE owner_id = ? ORDER BY at",
                String.class, margaret.getId());
    }

    private static Map<String, Object> letterTo(User person) {
        return Map.of("kind", "LETTER", "title", "For you", "body", "Dear", "audience", "PERSON",
                "audienceUserId", person.getId());
    }

    private User member(UserRole role) {
        String tag = "por" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(tag + "@example.test").username(tag)
                .passwordHash(encoder.encode(PASSWORD)).role(role).emailVerified(true).build());
    }

    private User relative() {
        User person = member(UserRole.FAMILY);
        familyLinks.save(FamilyLink.builder().elder(margaret).familyUser(person).initiatedBy(margaret)
                .relationship("Family").status(FamilyLinkStatus.ACTIVE).build());
        return person;
    }

    private record Reply(int status, String body) {
        JsonNode json() {
            try {
                return JSON.readTree(body);
            } catch (Exception e) {
                throw new IllegalStateException(body, e);
            }
        }
    }

    private Reply call(User as, String method, String path, Object body) {
        try {
            var sent = request(HttpMethod.valueOf(method), path).header("Authorization", "Bearer "
                    + jwt.generateToken(as.getId().toString(), as.getEmail(), as.getRole().name(),
                            as.getTokenVersion(), true));
            if (body != null) sent.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
            MockHttpServletResponse answer = mvc.perform(sent).andReturn().getResponse();
            return new Reply(answer.getStatus(), answer.getContentAsString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
