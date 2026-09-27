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
        OllamaClient client = new OllamaClient("http://127.0.0.1:1", "qwen2.5:7b", 2000, 2, 600, "30m", false);

        assertThatThrownBy(() -> client.generate("system", "{}"))
                .isInstanceOf(LlmUnavailableException.class);
    }

    @Test
    void sendsNumPredictAndTemperatureInOptions() throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> sentBody = new java.util.concurrent.atomic.AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", exchange -> {
            sentBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"message\":{\"role\":\"assistant\",\"content\":\"ok\"},\"done\":true,\"done_reason\":\"stop\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            OllamaClient client = new OllamaClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "qwen2.5:7b", 5_000, 1, 555, "45m", false);

            assertThat(client.generate("s", "{}")).isEqualTo("ok");
            assertThat(sentBody.get()).contains("\"num_predict\":555").contains("\"temperature\":0").contains("\"keep_alive\":\"45m\"").contains("\"think\":false");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void truncatedAnswer_dropsTheUnfinishedLastLine() {
        String cut = "- Asus Vivobook Go 15 ราคา 17,990 บาท\n- Asus Vivobook 15 ราคา 19,990 บาท\n- Asus Vivobook 16 หน่วยความจำเก็บข้อมูล: 51";

        assertThat(OllamaClient.dropUnfinishedLastLine(cut))
                .isEqualTo("- Asus Vivobook Go 15 ราคา 17,990 บาท\n- Asus Vivobook 15 ราคา 19,990 บาท");
        assertThat(OllamaClient.dropUnfinishedLastLine("บรรทัดเดียวที่ถูกตัด")).isEqualTo("บรรทัดเดียวที่ถูกตัด");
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
                    "http://127.0.0.1:" + server.getAddress().getPort(), "m", 10_000, 1, 600, "30m", false);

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
