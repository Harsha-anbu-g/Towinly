package com.towinly.assistant;

import com.sun.net.httpserver.HttpServer;
import com.towinly.auth.security.JwtUtil;
import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The database has ten connections. While Ask AI waits for its answers, the rest of Towinly needs all of them. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class SlowAnswersDbTest {

    private static final int AT_ONCE = 10;
    private static final CountDownLatch waiting = new CountDownLatch(AT_ONCE);
    private static final CountDownLatch answer = new CountDownLatch(1);
    private static final ExecutorService threads = Executors.newCachedThreadPool();
    private static HttpServer slowAi;

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired UserRepository users;
    @Autowired DataSource dataSource;

    @DynamicPropertySource
    static void aSlowAi(DynamicPropertyRegistry properties) throws Exception {
        slowAi = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), AT_ONCE);
        slowAi.setExecutor(threads);
        slowAi.createContext("/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            waiting.countDown();
            try {
                answer.await(8, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] reply = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Trust grows step by step.\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        slowAi.start();
        properties.add("llm.base-url", () -> "http://127.0.0.1:" + slowAi.getAddress().getPort());
        properties.add("llm.api-key", () -> "test");
        properties.add("llm.enabled", () -> "true");
        properties.add("embeddings.api-key", () -> "");
    }

    @AfterAll
    static void stop() {
        answer.countDown();
        slowAi.stop(0);
        threads.shutdownNow();
    }

    @Test
    void tenAnswersAtOnce_holdNoDatabaseConnection_andOtherPagesStillOpen() throws Exception {
        List<CompletableFuture<Integer>> asked = new ArrayList<>();
        for (int i = 0; i < AT_ONCE; i++) {
            String person = signedIn();
            asked.add(CompletableFuture.supplyAsync(() -> ask(person), threads));
        }
        assertThat(waiting.await(8, TimeUnit.SECONDS)).as("all ten questions reached the AI").isTrue();

        assertThat(dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections()).isZero();
        assertThat(mvc.perform(get("/api/profile/me").header("Authorization", signedIn())).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        answer.countDown();
        assertThat(asked).allSatisfy(one -> assertThat(one.get(10, TimeUnit.SECONDS)).isEqualTo(200));
    }

    private int ask(String person) {
        try {
            return mvc.perform(post("/api/assistant/chat").header("Authorization", person)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"How does trust work?\"}"))
                    .andReturn().getResponse().getStatus();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String signedIn() {
        String name = "slow" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
        User user = users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(UserRole.HELPER).emailVerified(true).build());
        return "Bearer " + jwtUtil.generateToken(user.getId().toString(), user.getEmail(), user.getRole().name(), user.getTokenVersion(), true);
    }
}
