package com.towinly.emergency;

import com.towinly.auth.security.JwtUtil;
import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.PhoneNumbers;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.emergency.repository.EmergencyContactRepository;
import com.towinly.emergency.service.SosService;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.twilio.Twilio;
import com.twilio.exception.ApiException;
import com.twilio.http.HttpClient;
import com.twilio.http.Request;
import com.twilio.http.Response;
import com.twilio.http.TwilioRestClient;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** An SOS and the emergency contacts on a real database, with a text company that never leaves this machine. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class SosDbTest {

    private static final String JANE = "+15145550123";
    private static final String TOM = "+15145550124";
    private static final String ANN = "+15145550125";

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired JdbcTemplate sql;
    @Autowired UserRepository users;
    @Autowired EmergencyContactRepository contacts;
    @Autowired FamilyLinkRepository familyLinks;
    @Autowired BlockService blocks;
    @Autowired SosService sosService;
    @Autowired HikariDataSource connections;
    @Autowired TransactionTemplate transaction;

    private final BlockingQueue<String> asked = new LinkedBlockingQueue<>();
    private volatile Function<String, Response> phoneCompany = to -> accepted();
    private SosService sos;

    @BeforeEach
    void switchTextingOn() {
        sos = AopTestUtils.getUltimateTargetObject(sosService);
        texting("AC-test", "token-test", "+15550009999");
        Twilio.init("AC-test", "token-test");
        Twilio.setRestClient(new TwilioRestClient.Builder("AC-test", "token-test").httpClient(new HttpClient() {
            @Override
            public Response makeRequest(Request request) {
                String to = request.getPostParams().get("To").get(0);
                asked.add(to);
                return phoneCompany.apply(to);
            }
        }).build());
    }

    @AfterEach
    void switchTextingOff() {
        texting("", "", "");
        ReflectionTestUtils.setField(sos, "textAnswerMillis", 12_000L);
        Twilio.setRestClient(null);
    }

    @Test
    void familyWhoCannotSeeTheAlertGetNoRowAndEndlessPressesStop() throws Exception {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        link(elder, daughter);
        blocks.block(daughter.getId(), elder.getId());

        for (int press = 0; press < 20; press++) press(elder).andExpect(status().isConflict());
        press(elder).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("You have pressed SOS many times. Please call your local emergency number."));

        blocks.unblock(daughter.getId(), elder.getId());
        mvc.perform(get("/api/family/alerts").header("Authorization", bearer(daughter)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alerts", hasSize(0)));
    }

    @Test
    void aFamilyMemberWhoseAccountIsClosedDoesNotCountAsTold() throws Exception {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);
        link(elder, son);
        sql.update("UPDATE users SET is_active = false WHERE id = ?", son.getId());

        press(elder).andExpect(status().isConflict()).andExpect(jsonPath("$.familyAlerted").value(false));

        assertThat(alertsOf(elder)).isZero();
    }

    @Test
    void familyIsToldBeforeTheTextsAndTheContactsAreTextedTogether() throws Exception {
        User elder = member(UserRole.ELDER);
        link(elder, member(UserRole.FAMILY));
        contact(elder, JANE);
        contact(elder, TOM);
        contact(elder, ANN);
        CountDownLatch allThree = new CountDownLatch(3);
        phoneCompany = to -> {
            allThree.countDown();
            boolean together = arrives(allThree);
            return together && alertsOf(elder) == 1 ? accepted() : refused();
        };

        press(elder).andExpect(status().isOk())
                .andExpect(jsonPath("$.contactsTexted").value(3)).andExpect(jsonPath("$.contactsTotal").value(3))
                .andExpect(jsonPath("$.familyAlerted").value(true)).andExpect(jsonPath("$.unsure").doesNotExist());
    }

    @Test
    void noDatabaseConnectionIsHeldWhileTexting() throws Exception {
        User elder = member(UserRole.ELDER);
        link(elder, member(UserRole.FAMILY));
        contact(elder, JANE);
        phoneCompany = to -> allConnectionsAreFree() ? accepted() : refused();

        press(elder).andExpect(status().isOk()).andExpect(jsonPath("$.contactsTexted").value(1));
    }

    @Test
    void whenTheFamilyAlertCannotBeWrittenTheTextsStillGoOutAndAreReported() throws Exception {
        User elder = member(UserRole.ELDER);
        link(elder, member(UserRole.FAMILY));
        contact(elder, JANE);
        String name = "sos_no_" + elder.getId().toString().replace("-", "");
        sql.execute("CREATE FUNCTION " + name + "() RETURNS trigger AS $$ BEGIN RAISE EXCEPTION 'no space'; END $$ LANGUAGE plpgsql");
        sql.execute("CREATE TRIGGER " + name + " BEFORE INSERT ON family_alerts FOR EACH ROW WHEN (NEW.elder_id = '"
                + elder.getId() + "') EXECUTE FUNCTION " + name + "()");
        try {
            press(elder).andExpect(status().isOk())
                    .andExpect(jsonPath("$.contactsTexted").value(1)).andExpect(jsonPath("$.familyAlerted").value(false));
            press(elder).andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Your alert was already sent.")));
        } finally {
            sql.execute("DROP TRIGGER " + name + " ON family_alerts");
            sql.execute("DROP FUNCTION " + name + "()");
        }
        assertThat(asked).containsExactly(JANE);
    }

    @Test
    void aTextWhoseAnswerWasLostIsNotCalledSentAndUsesUpTheHour() throws Exception {
        User elder = member(UserRole.ELDER);
        contact(elder, JANE);
        phoneCompany = to -> {
            throw new ApiException("Read timed out", new SocketTimeoutException("Read timed out"));
        };

        for (int press = 0; press < 5; press++) {
            press(elder).andExpect(status().isGatewayTimeout())
                    .andExpect(jsonPath("$.contactsTexted").doesNotExist())
                    .andExpect(jsonPath("$.contactsTotal").doesNotExist())
                    .andExpect(jsonPath("$.message")
                            .value("Your SOS may already have been sent. Please call your emergency contact to be sure."));
        }
        press(elder).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("You have sent several alerts this hour.")));
        assertThat(asked).hasSize(5);
    }

    @Test
    void aPhoneCompanyThatHangsForOneContactDoesNotHoldBackTheAnswer() throws Exception {
        User elder = member(UserRole.ELDER);
        contact(elder, JANE);
        contact(elder, TOM);
        ReflectionTestUtils.setField(sos, "textAnswerMillis", 500L);
        CountDownLatch answerRead = new CountDownLatch(1);
        phoneCompany = to -> {
            if (to.equals(JANE)) arrives(answerRead);
            return accepted();
        };

        try {
            press(elder).andExpect(status().isOk())
                    .andExpect(jsonPath("$.contactsTexted").value(1)).andExpect(jsonPath("$.contactsTotal").value(2))
                    .andExpect(jsonPath("$.unsure").value(true));
        } finally {
            answerRead.countDown();
        }
    }

    @Test
    void aReunionTextWaitsForTheSaveAndRunsBesideTheRequest() throws Exception {
        User elder = member(UserRole.ELDER);
        contact(elder, JANE);
        BlockingQueue<String> threads = new LinkedBlockingQueue<>();
        phoneCompany = to -> {
            threads.add(Thread.currentThread().getName());
            return accepted();
        };

        transaction.executeWithoutResult(saving -> {
            sosService.notifyReunionPlanned(elder.getId(), "Sunday", "the hall");
            saving.setRollbackOnly();
        });
        transaction.executeWithoutResult(saving -> {
            sosService.notifyReunionPlanned(elder.getId(), "Sunday", "the hall");
            assertThat(asked).isEmpty();
        });

        assertThat(threads.poll(5, TimeUnit.SECONDS)).isEqualTo("outside-call");
        assertThat(asked).containsExactly(JANE);
    }

    @Test
    void aFullNumberTakesThePlaceOfTheSameOneWithoutItsCountryAndOfNoOther() throws Exception {
        User elder = member(UserRole.ELDER);
        sql.update("UPDATE users SET phone = ? WHERE id = ?", "+4477" + digits(8), elder.getId());
        contact(elder, "020 7946 0105");
        contact(elder, "020 7946 0199");
        contact(elder, JANE);

        add(elder, "+44 20 7946 0123").andExpect(status().isConflict());
        assertThat(phonesOf(elder)).containsExactlyInAnyOrder("020 7946 0105", "020 7946 0199", JANE);

        add(elder, "+44 20 7946 0105").andExpect(status().isOk()).andExpect(jsonPath("$.needsCountryCode").value(false));
        assertThat(phonesOf(elder)).containsExactlyInAnyOrder("+442079460105", "020 7946 0199", JANE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"+44 (0)20 %s", "+44 020 %s", "0044 (0)20 %s", "020 %s", "011 44 20 %s"})
    void aNumberSomebodySavedInAnOldSpellingIsTaken(String spelling) {
        String rest = digits(8);
        User owner = member(UserRole.ELDER);
        sql.update("UPDATE users SET phone = ? WHERE id = ?",
                spelling.formatted(rest.substring(0, 4) + " " + rest.substring(4)), owner.getId());

        assertThat(users.someoneElseHasPhone(PhoneNumbers.storedForms("+4420" + rest), UUID.randomUUID())).isTrue();
        assertThat(users.someoneElseHasPhone(PhoneNumbers.storedForms("+4420" + rest), owner.getId())).isFalse();
    }

    private ResultActions press(User elder) throws Exception {
        return mvc.perform(post("/api/emergency/sos").header("Authorization", bearer(elder)));
    }

    private ResultActions add(User elder, String phone) throws Exception {
        return mvc.perform(post("/api/emergency/contacts").header("Authorization", bearer(elder))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Jane\",\"phone\":\"" + phone + "\",\"relationship\":\"Friend\",\"inactivityDays\":3}"));
    }

    private int alertsOf(User elder) {
        return sql.queryForObject("SELECT count(*) FROM family_alerts WHERE elder_id = ?", Integer.class, elder.getId());
    }

    private List<String> phonesOf(User elder) {
        return contacts.findByElderId(elder.getId()).stream().map(EmergencyContact::getPhone).toList();
    }

    private boolean allConnectionsAreFree() {
        for (int look = 0; look < 20; look++) {
            if (connections.getHikariPoolMXBean().getActiveConnections() == 0) return true;
            arrivesWithin(new CountDownLatch(1), 50);
        }
        return false;
    }

    private static boolean arrives(CountDownLatch latch) {
        return arrivesWithin(latch, 5000);
    }

    private static boolean arrivesWithin(CountDownLatch latch, long millis) {
        try {
            return latch.await(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static Response accepted() {
        return new Response("{\"sid\":\"SM1\",\"status\":\"queued\"}", 201);
    }

    private static Response refused() {
        return new Response("{\"code\":21211,\"message\":\"no\",\"status\":400}", 400);
    }

    private void texting(String accountSid, String authToken, String fromNumber) {
        ReflectionTestUtils.setField(sos, "accountSid", accountSid);
        ReflectionTestUtils.setField(sos, "authToken", authToken);
        ReflectionTestUtils.setField(sos, "fromNumber", fromNumber);
    }

    private static String digits(int howMany) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < howMany; i++) digits.append(ThreadLocalRandom.current().nextInt(1, 10));
        return digits.toString();
    }

    private User member(UserRole role) {
        String name = "sos" + UUID.randomUUID().toString().replace("-", "").substring(0, 15);
        return users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(role).emailVerified(true).build());
    }

    private void link(User elder, User family) {
        familyLinks.save(FamilyLink.builder().elder(elder).familyUser(family).initiatedBy(elder)
                .relationship("Daughter").status(FamilyLinkStatus.ACTIVE).build());
    }

    private void contact(User elder, String phone) {
        contacts.save(EmergencyContact.builder().elder(elder).name("Jane").phone(phone).build());
    }

    private String bearer(User user) {
        return "Bearer " + jwtUtil.generateToken(user.getId().toString(), user.getEmail(), user.getRole().name(), 0);
    }
}
