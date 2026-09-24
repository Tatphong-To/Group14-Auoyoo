package com.itproject.backend.llm;

import com.itproject.backend.exception.LlmBusyException;
import com.itproject.backend.exception.LlmUnavailableException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OllamaClientTest {

    @Test
    void unreachableOllama_throwsLlmUnavailable() {
        // port 1 ไม่มีอะไรฟังอยู่ -> connection refused ทันที (จำลอง Ollama ไม่ได้เปิด)
        OllamaClient client = new OllamaClient("http://127.0.0.1:1", "qwen2.5:7b", 2000, 2);

        assertThatThrownBy(() -> client.generate("system", "{}"))
                .isInstanceOf(LlmUnavailableException.class);
    }

    @Test
    void whenAllSlotsBusy_failsFastWithLlmBusy_andSlotIsReleasedAfterwards() throws Exception {
        CountDownLatch requestArrived = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", exchange -> {
            requestArrived.countDown();
            try {
                release.await(10, TimeUnit.SECONDS); // จำลอง Ollama ที่กำลังคิดอยู่นาน ๆ
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "{\"message\":{\"role\":\"assistant\",\"content\":\"ok\"},\"done\":true}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        try {
            OllamaClient client = new OllamaClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "m", 10_000, 1);

            CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> client.generate("s", "{}"));
            assertThat(requestArrived.await(5, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> client.generate("s", "{}")).isInstanceOf(LlmBusyException.class);

            release.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("ok");
            assertThat(client.generate("s", "{}")).isEqualTo("ok");
        } finally {
            release.countDown();
            server.stop(0);
        }
    }
}
