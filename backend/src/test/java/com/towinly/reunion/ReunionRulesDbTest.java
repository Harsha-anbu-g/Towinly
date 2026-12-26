package com.towinly.reunion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.auth.security.JwtUtil;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.notification.service.ExpoPushService;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.reunion.service.ReunionOrganiserAccess;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** A reunion walked from the plan to the send-off with real rows and the whole request. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class ReunionRulesDbTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String STEPPED_DOWN = "Your organiser stepped down";
    private static final String PLAN_CHANGED = "The plan has changed";

    @MockitoBean ExpoPushService push;
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired JdbcTemplate sql;
    @Autowired UserRepository users;
    @Autowired HelperProfileRepository helperProfiles;
    @Autowired ConnectionRepository connections;
    @Autowired FamilyLinkRepository familyLinks;
    @Autowired ReunionOrganiserAccess access;

    private User elder;
    private User helper;
    private UUID friendship;
    private String reunion;
    private String guest;

    @BeforeEach
    void aReunionThatWaitsForThePlanWithOneGuestComing() {
        elder = member(UserRole.ELDER);
        helper = member(UserRole.HELPER);
        helperProfiles.save(HelperProfile.builder().user(helper).name("Priya Nair").age(30).build());
        friendship = friends(helper);
        reunion = plannedBy(helper);
        guest = addComingGuest(helper, reunion);
        assertThat(step(advance("FINDING"))).isEqualTo("PLAN");
        clearInvocations(push);
    }

    @Test
    void theElderApprovesOnlyTheDayAndPlaceSheRead() {
        plan("Saturday, 2 + 3 pm", "The library & café");
        plan("Sunday", "My house");

        Reply stale = approve("Saturday, 2 + 3 pm", "The library & café");

        assertThat(stale.status()).isEqualTo(400);
        assertThat(stale.json().get("message").asText()).isEqualTo("The plan has changed. Please read it again.");
        assertThat(step(call(elder, "GET", path(""), null))).isEqualTo("PLAN");
        assertThat(sql.queryForObject("SELECT count(*) FROM family_alerts WHERE elder_id = ?", Integer.class,
                elder.getId())).isZero();
        assertThat(approve("Sunday", "The library & café").status()).isEqualTo(400);

        plan("Saturday, 2 + 3 pm", "The library & café");
        assertThat(step(approve("Saturday, 2 + 3 pm", "The library & café"))).isEqualTo("DAY");
    }

    @Test
    void anAppThatDoesNotSendThePlanCanStillApproveIt() {
        plan("Saturday", "The library");

        assertThat(step(advance("PLAN"))).isEqualTo("DAY");
    }

    @Test
    void theElderIsToldOnceWhenTheOrganiserChangesAPlanSheMayAlreadyHaveRead() {
        plan("Saturday", "The library");
        verify(push, never()).sendToUser(eq(elder.getId()), any(), any(), any());

        plan("Saturday", "The library");
        verify(push, never()).sendToUser(eq(elder.getId()), any(), any(), any());

        plan("Sunday", "The library");
        verify(push).sendToUser(eq(elder.getId()), eq(PLAN_CHANGED),
                eq("Priya Nair changed the plan for your reunion. Please read it again."),
                eq(Map.of("type", "reunion", "reunionId", reunion)));

        call(elder, "PUT", path("/plan"), Map.of("plannedOn", "Monday", "venue", "The library"));
        verify(push).sendToUser(eq(elder.getId()), eq(PLAN_CHANGED), any(), any());
    }

    @Test
    void aPlanIsNotApprovedWhenNobodyIsComingAnyMore() {
        plan("Saturday", "The library");
        setState(helper, reunion, guest, "CANNOT_COME");

        Reply refused = advance("PLAN");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.json().get("message").asText())
                .isEqualTo("At least one guest needs to be coming before you approve the plan.");
        setState(helper, reunion, guest, "COMING");
        assertThat(step(advance("PLAN"))).isEqualTo("DAY");
    }

    @Test
    void aGuestCanStillBeCheckedInAfterTheDayWasEndedTooEarly() {
        plan("Saturday", "The library");
        advance("PLAN");
        assertThat(step(advance("DAY"))).isEqualTo("SEND_OFF");

        Reply arrived = call(helper, "POST", path("/guests/" + guest + "/arrived"), null);

        assertThat(arrived.status()).isEqualTo(200);
        assertThat(arrived.json().get("arrivedCount").asInt()).isEqualTo(1);
        assertThat(call(elder, "POST", path("/close"), Map.of()).status()).isEqualTo(400);
        assertThat(call(elder, "POST", path("/guests/" + guest + "/home"), null).status()).isEqualTo(200);
        assertThat(step(call(elder, "POST", path("/close"), Map.of()))).isEqualTo("DONE");
    }

    @Test
    void anArrivalMarkedByMistakeCanBeTakenBackUntilTheGuestIsHome() {
        String arrivedPath = path("/guests/" + guest + "/arrived");
        plan("Saturday", "The library");
        assertThat(call(elder, "DELETE", arrivedPath, null).status()).isEqualTo(400);
        advance("PLAN");

        call(helper, "POST", arrivedPath, null);
        assertThat(arrivals(call(helper, "POST", arrivedPath, null))).isEqualTo(1);
        assertThat(arrivals(call(helper, "DELETE", arrivedPath, null))).isZero();
        assertThat(arrivals(call(helper, "DELETE", arrivedPath, null))).isZero();

        call(helper, "POST", arrivedPath, null);
        advance("DAY");
        assertThat(call(member(UserRole.HELPER), "DELETE", arrivedPath, null).status()).isEqualTo(403);
        assertThat(arrivals(call(elder, "DELETE", arrivedPath, null))).isZero();

        call(elder, "POST", arrivedPath, null);
        call(elder, "POST", path("/guests/" + guest + "/home"), null);
        Reply tooLate = call(elder, "DELETE", arrivedPath, null);
        assertThat(tooLate.status()).isEqualTo(400);
        assertThat(tooLate.json().get("message").asText()).isEqualTo("This guest is already marked as home.");
    }

    @Test
    void theElderIsToldWhenTheOrganiserEndsTheFriendship() {
        assertThat(call(helper, "DELETE", "/api/connections/" + friendship, null).status()).isBetween(200, 204);

        assertThat(step(call(elder, "GET", path(""), null))).isEqualTo("ORGANISER");
        verify(push).sendToUser(elder.getId(), STEPPED_DOWN,
                "Priya Nair can no longer plan the reunion. Please choose someone else.",
                Map.of("type", "reunion", "reunionId", reunion));
    }

    @Test
    void theElderIsToldWhenTheOrganiserDeletesTheirAccount() {
        assertThat(call(helper, "DELETE", "/api/account", null).status()).isEqualTo(204);

        assertThat(step(call(elder, "GET", path(""), null))).isEqualTo("ORGANISER");
        verify(push).sendToUser(eq(elder.getId()), eq(STEPPED_DOWN), contains("Priya Nair"), any());
    }

    @Test
    void theElderIsToldWhenAFamilyOrganiserUnlinks() {
        User daughter = member(UserRole.FAMILY);
        UUID link = familyLinks.save(FamilyLink.builder().elder(elder).familyUser(daughter).initiatedBy(elder)
                .relationship("Daughter").status(FamilyLinkStatus.ACTIVE).build()).getId();
        String second = plannedBy(daughter);

        assertThat(call(daughter, "DELETE", "/api/family/links/" + link, null).status()).isBetween(200, 204);

        verify(push).sendToUser(eq(elder.getId()), eq(STEPPED_DOWN), any(),
                eq(Map.of("type", "reunion", "reunionId", second)));
    }

    @Test
    void theElderIsNotToldWhatSheDidHerself() {
        assertThat(call(elder, "DELETE", "/api/connections/" + friendship, null).status()).isBetween(200, 204);

        assertThat(step(call(elder, "GET", path(""), null))).isEqualTo("ORGANISER");
        verify(push, never()).sendToUser(eq(elder.getId()), any(), any(), any());
    }

    @Test
    void aBlockFreesTheSeatWithoutAWord() {
        assertThat(call(helper, "POST", "/api/blocks", Map.of("blockedUserId", elder.getId())).status()).isBetween(200, 204);

        assertThat(step(call(elder, "GET", path(""), null))).isEqualTo("ORGANISER");
        verify(push, never()).sendToUser(eq(elder.getId()), any(), any(), any());
    }

    @Test
    void aSuspendedPersonMayNotOrganise() {
        String second = call(elder, "POST", "/api/reunions", Map.of("institution", "Second")).json().get("id").asText();
        sql.update("UPDATE users SET is_active = false WHERE id = ?", helper.getId());

        assertThat(access.mayOrganise(elder.getId(), helper.getId())).isFalse();
        assertThat(call(elder, "GET", "/api/reunions/" + second + "/organisers", null).json()).isEmpty();
        assertThat(choose(second, helper).status()).isEqualTo(403);
    }

    // ---- helpers ----

    private String path(String tail) {
        return "/api/reunions/" + reunion + tail;
    }

    private Reply advance(String from) {
        return call(elder, "POST", path("/advance?from=" + from), null);
    }

    private Reply approve(String plannedOn, String venue) {
        return call(elder, "POST", path("/advance?from=PLAN&plannedOn=" + encoded(plannedOn)
                + "&venue=" + encoded(venue)), null);
    }

    private static String encoded(String text) {
        return UriUtils.encode(text, StandardCharsets.UTF_8);
    }

    private void plan(String day, String place) {
        assertThat(call(helper, "PUT", path("/plan"), Map.of("plannedOn", day, "venue", place)).status()).isEqualTo(200);
    }

    private String plannedBy(User organiser) {
        String id = call(elder, "POST", "/api/reunions", Map.of("institution", "Class of 1968")).json().get("id").asText();
        assertThat(choose(id, organiser).status()).isEqualTo(200);
        return id;
    }

    private Reply choose(String reunionId, User organiser) {
        return call(elder, "POST", "/api/reunions/" + reunionId + "/organiser", Map.of("organiserId", organiser.getId()));
    }

    private String addComingGuest(User organiser, String reunionId) {
        String id = call(organiser, "POST", "/api/reunions/" + reunionId + "/guests", Map.of("name", "Old Friend"))
                .json().get("guests").get(0).get("id").asText();
        setState(organiser, reunionId, id, "COMING");
        return id;
    }

    private void setState(User organiser, String reunionId, String guestId, String state) {
        assertThat(call(organiser, "PATCH", "/api/reunions/" + reunionId + "/guests/" + guestId + "/state",
                Map.of("state", state)).status()).isEqualTo(200);
    }

    private static String step(Reply reply) {
        assertThat(reply.status()).isEqualTo(200);
        return reply.json().get("step").asText();
    }

    private static int arrivals(Reply reply) {
        assertThat(reply.status()).isEqualTo(200);
        return reply.json().get("arrivedCount").asInt();
    }

    private User member(UserRole role) {
        String tag = "reu" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(tag + "@example.test").username(tag)
                .passwordHash("x").role(role).emailVerified(true).build());
    }

    private UUID friends(User other) {
        return connections.save(Connection.builder().userA(elder).userB(other).initiatedBy(other)
                .status(ConnectionStatus.ACTIVE).currentTrustLevel(TrustLevel.TRUSTED).build()).getId();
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
            var sent = request(HttpMethod.valueOf(method), URI.create(path)).header("Authorization", "Bearer "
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
