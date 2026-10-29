package com.itproject.backend.llm;

import com.itproject.backend.exception.LlmUnavailableException;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TC-AI-008: Ollama ตอบช้าเกิน timeout / HTTP 500 / 404 (model not found) -> LlmUnavailableException ทุกกรณี
 * ใช้ HttpServer ปลอมบน 127.0.0.1 port สุ่ม เหมือน OllamaClientTest — ไม่เรียก Ollama จริง
 * การแปลง LlmUnavailableException เป็น 503 ที่ endpoint ทดสอบแล้วใน RecommendationControllerTest.ollamaDown_returns503WithThaiMessage
 */
class OllamaClientFailureModesTest {

    @Test
    void slowerThanTimeout_failsWithLlmUnavailable_withoutWaitingForTheAnswer() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        HttpServer server = fakeOllama(exchange -> {
            try {
                release.await(10, TimeUnit.SECONDS); // จำลองโมเดลตอบช้า
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, 200, "{\"message\":{\"role\":\"assistant\",\"content\":\"late\"},\"done\":true}");
        });
        try {
            OllamaClient client = clientFor(server, 500);

            long started = System.nanoTime();
            assertThatThrownBy(() -> client.generate("s", "{}")).isInstanceOf(LlmUnavailableException.class);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

            // timeout 500 ms ทำงานจริง — ไม่รอจนเซิร์ฟเวอร์ตอบ (10 วินาที)
            assertThat(elapsedMs).isLessThan(5_000);
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    @Test
    void http500_failsWithLlmUnavailable() throws Exception {
        HttpServer server = fakeOllama(exchange -> respond(exchange, 500, "{\"error\":\"internal error\"}"));
        try {
            assertThatThrownBy(() -> clientFor(server, 5_000).generate("s", "{}"))
                    .isInstanceOf(LlmUnavailableException.class);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void http404ModelNotFound_failsWithLlmUnavailable() throws Exception {
        HttpServer server = fakeOllama(exchange -> respond(exchange, 404, "{\"error\":\"model \\\"m\\\" not found, try pulling it first\"}"));
        try {
            assertThatThrownBy(() -> clientFor(server, 5_000).generateJson("s", "{}"))
                    .isInstanceOf(LlmUnavailableException.class);
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer fakeOllama(HttpHandler chat) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", chat);
        server.start();
        return server;
    }

    private static OllamaClient clientFor(HttpServer server, long timeoutMs) {
        return new OllamaClient("http://127.0.0.1:" + server.getAddress().getPort(), "m", timeoutMs, 1, 600, "30m", false, 1_000);
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws java.io.IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
