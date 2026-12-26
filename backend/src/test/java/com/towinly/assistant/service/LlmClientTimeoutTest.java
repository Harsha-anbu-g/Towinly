package com.towinly.assistant.service;

import com.sun.net.httpserver.HttpServer;
import com.towinly.assistant.dto.ChatMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** A call that was sent and never answered in time is counted; a refused or failed one is not. */
class LlmClientTimeoutTest {

    private static final String PROMPT = "p".repeat(4000);
    private static final List<ChatMessage> QUESTION = List.of(new ChatMessage("user", "How does trust work?"));

    private HttpServer server;
    private ExecutorService threads;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int slowCalls;
    private volatile int status = 200;

    @BeforeEach
    void setUp() throws Exception {
        threads = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(threads);
        server.createContext("/chat/completions", x -> {
            x.getRequestBody().readAllBytes();
            if (calls.incrementAndGet() <= slowCalls) pause();
            byte[] body = ("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Slowly.\"}}],"
                    + "\"usage\":{\"prompt_tokens\":1000,\"completion_tokens\":50}}").getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", "application/json");
            x.sendResponseHeaders(status, body.length);
            x.getResponseBody().write(body);
            x.close();
        });
        server.start();
    }

    private static void pause() {
        try {
            Thread.sleep(600);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        threads.shutdownNow();
    }

    private LlmClient client(int port) {
        return new LlmClient("http://127.0.0.1:" + port, "test", "model", true, "none", 150);
    }

    private Optional<LlmReply> ask() {
        return client(server.getAddress().getPort()).complete(PROMPT, QUESTION);
    }

    @Test
    void bothTriesOfASlowCall_areCounted() {
        slowCalls = 2;

        LlmReply reply = ask().orElseThrow();

        assertThat(calls).hasValue(2);
        assertThat(reply.answered()).isFalse();
        assertThat(reply.totalTokens()).isBetween(2000, 2200);
    }

    @Test
    void anAnswerOnTheSecondTry_carriesTheFirstTryToo() {
        slowCalls = 1;

        LlmReply reply = ask().orElseThrow();

        assertThat(reply.text()).isEqualTo("Slowly.");
        assertThat(reply.totalTokens()).isBetween(2050, 2150);
    }

    @Test
    void aQuickAnswer_costsWhatTheUsageSays() {
        assertThat(ask().orElseThrow().totalTokens()).isEqualTo(1050);
    }

    @Test
    void anErrorAnswer_costsNothing() {
        status = 503;

        assertThat(ask()).isEmpty();
    }

    @Test
    void aRefusedConnection_costsNothing() {
        int port = server.getAddress().getPort();
        server.stop(0);

        assertThat(client(port).complete(PROMPT, QUESTION)).isEmpty();
    }

    @Test
    void aConnectionThatNeverOpened_isNotATimeoutOfTheAnswer() {
        assertThat(LlmClient.isReadTimeout(new SocketTimeoutException("Connect timed out"))).isFalse();
        assertThat(LlmClient.isReadTimeout(new RuntimeException(new SocketTimeoutException("Read timed out")))).isTrue();
    }
}
