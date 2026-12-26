package com.towinly.common.seed;

import com.jayway.jsonpath.JsonPath;
import com.towinly.account.AccountService;
import com.towinly.admin.AdminService;
import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.repository.UserRepository;
import com.towinly.auth.security.JwtUtil;
import com.towinly.connection.repository.ConnectionRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.demo.seed-enabled=true", "app.demo.reset-enabled=true"})
@AutoConfigureMockMvc
@DirtiesContext
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class DemoResetDbTest {

    private static final String MARGARET = DemoDataSeeder.ELDER_DEMO_EMAIL;
    private static final String NINA = "demo.nina@towin.app";
    private static final String TOM = "demo.tom@towin.app";

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired DemoDataSeeder seeder;
    @Autowired DemoResetCoordinator resets;
    @Autowired AdminService adminService;
    @Autowired AccountService accounts;
    @Autowired BlockService blockService;
    @Autowired UserRepository users;
    @Autowired ConnectionRepository connections;
    @Autowired CacheManager caches;

    @AfterAll
    static void leaveNoDemoBehind(@Autowired UserRepository users, @Autowired AccountService accounts) {
        users.findIdsByEmailIn(DemoDataSeeder.DEMO_EMAILS).forEach(accounts::purgeUserData);
    }

    @Test
    void aDemoAccountCannotDeleteItself() throws Exception {
        UUID before = demo(NINA).getId();

        send(delete("/api/account"), demo(NINA), 409);

        assertThat(demo(NINA).getId()).isEqualTo(before);
    }

    @Test
    void anAccountMadeAgainByTheAdminsResetIsWatchedToo() throws Exception {
        accounts.purgeUserData(demo(TOM).getId());
        adminService.resetDemoData();
        forgetPlannedReset();

        send(put("/api/profile/location").contentType(MediaType.APPLICATION_JSON)
                .content("{\"city\":\"Visitor Town\"}"), demo(TOM), 200);

        assertThat(resetPlanned()).isTrue();
        forgetPlannedReset();
    }

    @Test
    void theResetTakesBackEveryBlockAVisitorMade() throws Exception {
        UUID margaret = demo(MARGARET).getId();
        Set<String> before = friendsOf(margaret);
        assertThat(before).isNotEmpty();
        Set<UUID> others = connections.findAllByUser(margaret).stream()
                .map(c -> c.getOtherUser(margaret).getId()).collect(Collectors.toSet());
        others.forEach(other -> blockService.block(margaret, other));
        blockService.block(others.iterator().next(), margaret);
        assertThat(friendsOf(margaret)).isEmpty();
        caches.getCache("discovery-helpers").put("somebody", "old");

        seeder.resetDemo();

        assertThat(friendsOf(margaret)).isEqualTo(before);
        assertThat(blockService.blockersOf(margaret)).isEmpty();
        assertThat(caches.getCache("discovery-helpers").get("somebody")).isNull();
    }

    @Test
    void aStartOfTheServerTakesBackBlocksAsWell() {
        UUID margaret = demo(MARGARET).getId();
        blockService.block(margaret, demo(NINA).getId());

        seeder.run(null);

        assertThat(blockService.blockedBy(margaret)).isEmpty();
    }

    @Test
    void theSealedBoxOpensWithThePublishedPasswordAfterAVisitorChangedIt() throws Exception {
        send(post("/api/auth/change-password").contentType(MediaType.APPLICATION_JSON).content(
                "{\"currentPassword\":\"" + DemoDataSeeder.ELDER_DEMO_PASSWORD + "\",\"newPassword\":\"my own choice of words 3\"}"),
                demo(MARGARET), 200);
        assertThat(demo(MARGARET).getCredentialChangedAt()).isNotNull();

        seeder.resetDemo();

        String box = send(get("/api/passon/sealed"), demo(MARGARET), 200);
        String item = box.replaceAll("(?s).*?\"id\":\"([0-9a-f-]{36})\".*", "$1");
        send(post("/api/passon/sealed/" + item + "/reveal").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"" + DemoDataSeeder.ELDER_DEMO_PASSWORD + "\"}"), demo(MARGARET), 200);
    }

    private Set<String> friendsOf(UUID id) throws Exception {
        List<String> names = JsonPath.read(send(get("/api/connections?size=100"),
                users.findById(id).orElseThrow(), 200), "$[*].otherUserName");
        return Set.copyOf(names);
    }

    private boolean resetPlanned() {
        return ReflectionTestUtils.getField(resets, "pending") != null;
    }

    private void forgetPlannedReset() {
        ScheduledFuture<?> pending = (ScheduledFuture<?>) ReflectionTestUtils.getField(resets, "pending");
        if (pending != null) pending.cancel(false);
        ReflectionTestUtils.setField(resets, "pending", null);
    }

    private User demo(String email) {
        return users.findByEmail(email).orElseThrow();
    }

    private String send(MockHttpServletRequestBuilder request, User as, int expected) throws Exception {
        String token = jwtUtil.generateToken(as.getId().toString(), as.getEmail(), as.getRole().name(),
                as.getTokenVersion(), true);
        return mvc.perform(request.header("Authorization", "Bearer " + token))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }
}
