package com.towinly.geocoding;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.towinly.auth.security.JwtUtil;
import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.profile.service.ProfileService;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The place search against a stand-in for the map company. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class PlaceSearchDbTest {

    private static final String MONTREAL = """
            [{"lat":"45.5","lon":"-73.58","display_name":"Montreal, Quebec, Canada",
              "address":{"city":"Montreal","state":"Quebec","country":"Canada"}}]""";

    private static HttpServer mapCompany;
    private static final AtomicInteger calls = new AtomicInteger();
    private static volatile int answerStatus;
    private static volatile String answer;
    private static volatile Runnable whileAsked;
    private static volatile Runnable whileWaiting;

    /** The real pace is covered by MapCallPaceTest; here nobody has to wait for it. */
    @TestConfiguration
    static class NoWaiting {
        @Bean
        @Primary
        MapCallPace testPace() {
            return new MapCallPace() {
                @Override
                void waitForTurn() {
                    whileWaiting.run();
                }
            };
        }
    }

    @DynamicPropertySource
    static void standIn(DynamicPropertyRegistry registry) throws Exception {
        mapCompany = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mapCompany.createContext("/", PlaceSearchDbTest::answer);
        mapCompany.start();
        String address = "http://127.0.0.1:" + mapCompany.getAddress().getPort();
        registry.add("nominatim.base-url", () -> address);
        registry.add("zippopotam.base-url", () -> address);
    }

    private static void answer(HttpExchange exchange) throws java.io.IOException {
        calls.incrementAndGet();
        whileAsked.run();
        byte[] body = answer.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(answerStatus, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    @AfterAll
    static void stop() {
        mapCompany.stop(0);
    }

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired UserRepository users;
    @Autowired ProfileService profileService;
    @Autowired HikariDataSource pool;

    @BeforeEach
    void theMapCompanyWorks() {
        calls.set(0);
        answerStatus = 200;
        answer = MONTREAL;
        whileAsked = () -> { };
        whileWaiting = () -> { };
    }

    @Test
    void anOutageIsSaidPlainlyAndForgottenAsSoonAsItIsOver() throws Exception {
        User me = member();
        String town = "Montreal " + UUID.randomUUID();
        answerStatus = 503;
        search(me, town).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status", is(503)))
                .andExpect(jsonPath("$.message", is("We can't look up places right now. Please try again in a minute.")));

        answerStatus = 200;
        search(me, town).andExpect(status().isOk()).andExpect(jsonPath("$.city", is("Montreal")));
    }

    @Test
    void aPlaceThatDoesNotExistIsRememberedAsNotFound() throws Exception {
        User me = member();
        String nowhere = "Nowhere " + UUID.randomUUID();
        answer = "[]";
        search(me, nowhere).andExpect(status().isNotFound());
        search(me, nowhere).andExpect(status().isNotFound());

        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void onePersonHasTwentyNewSearchesAMinuteAndRepeatsAreFree() throws Exception {
        User me = member();
        String tag = UUID.randomUUID().toString();
        for (int i = 0; i < 20; i++) search(me, tag + " " + i).andExpect(status().isOk());
        for (int i = 0; i < 20; i++) search(me, tag + " " + i).andExpect(status().isOk());

        search(me, tag + " 21").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message", is("Too many requests. Please wait a minute and try again.")));
        search(me, tag + " 1").andExpect(status().isOk());
        search(member(), tag + " 21").andExpect(status().isOk());
        assertThat(calls.get()).isEqualTo(21);
    }

    @Test
    void aTextTooLongToBeAPlaceIsNotPassedOn() throws Exception {
        search(member(), "a".repeat(5000)).andExpect(status().isNotFound());

        assertThat(calls.get()).isZero();
    }

    @Test
    void whatPeopleTypedIsNotWrittenToTheLog(CapturedOutput log) throws Exception {
        answerStatus = 503;
        search(member(), "77 Secret Home Road").andExpect(status().isServiceUnavailable());
        search(member(), "H3H 1H4").andExpect(status().isServiceUnavailable());

        assertThat(log.getOut()).contains("Forward geocode failed", "Postcode lookup failed")
                .doesNotContain("Secret").doesNotContain("H3H");
    }

    @Test
    void theTownIsClearedOnlyWhenThePersonMovedAndNobodyKnowsTheNewTown() {
        User me = member();
        double north = 50 + Math.random() * 20;
        answer = "{\"address\":{\"city\":\"Toronto\"}}";
        profileService.updateLocation(me.getId(), north, -79.38, null);
        assertThat(reload(me).getCity()).isEqualTo("Toronto");

        answerStatus = 503;
        profileService.updateLocation(me.getId(), north + 0.0001, -79.38, null);
        assertThat(reload(me).getCity()).isEqualTo("Toronto");

        profileService.updateLocation(me.getId(), north - 5, -123.12, null);
        assertThat(reload(me).getCity()).isNull();
        assertThat(reload(me).getLocationLng()).isEqualByComparingTo("-123.12");

        profileService.updateLocation(me.getId(), north - 7, -123.12, "Vancouver");
        assertThat(reload(me).getCity()).isEqualTo("Vancouver");
    }

    @Test
    void aPositionIsSavedEvenWhenItsOwnerLookedUpTooMany() {
        User me = member();
        answer = "{\"address\":{\"city\":\"Toronto\"}}";
        double west = -70 - Math.random() * 20;
        for (int i = 0; i < 25; i++) profileService.updateLocation(me.getId(), 20.0 + i, west, null);

        assertThat(calls.get()).isEqualTo(20);
        assertThat(reload(me).getLocationLat()).isEqualByComparingTo("44");
        assertThat(reload(me).getCity()).isNull();
    }

    @Test
    void noDatabaseConnectionIsHeldWhileTheMapCompanyIsAskedOrWaitedFor() throws Exception {
        AtomicInteger held = new AtomicInteger();
        AtomicInteger looked = new AtomicInteger();
        Runnable look = () -> {
            looked.incrementAndGet();
            held.addAndGet(pool.getHikariPoolMXBean().getActiveConnections());
        };
        whileAsked = look;
        whileWaiting = look;
        User me = member();

        answer = "{\"address\":{\"city\":\"Toronto\"}}";
        mvc.perform(put("/api/profile/location").header("Authorization", signedIn(me))
                .contentType("application/json")
                .content("{\"locationLat\":" + (10 + Math.random() * 20) + ",\"locationLng\":-79.38}")).andExpect(status().isOk());
        answer = MONTREAL;
        search(me, "Montreal " + UUID.randomUUID()).andExpect(status().isOk());

        assertThat(looked.get()).isEqualTo(4);
        assertThat(held.get()).isZero();
        assertThat(reload(me).getCity()).isEqualTo("Toronto");
    }

    private ResultActions search(User who, String text) throws Exception {
        return mvc.perform(get("/api/geocode/search").param("q", text).header("Authorization", signedIn(who)));
    }

    private String signedIn(User who) {
        return "Bearer " + jwtUtil.generateToken(who.getId().toString(), who.getEmail(),
                who.getRole().name(), who.getTokenVersion(), true);
    }

    private User reload(User user) {
        return users.findById(user.getId()).orElseThrow();
    }

    private User member() {
        String name = "place" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name).passwordHash("x")
                .role(UserRole.HELPER).emailVerified(true).build());
    }
}
