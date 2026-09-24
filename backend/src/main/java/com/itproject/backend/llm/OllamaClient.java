package com.itproject.backend.llm;

import com.itproject.backend.exception.LlmBusyException;
import com.itproject.backend.exception.LlmUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

@Component
public class OllamaClient {

    private final RestClient restClient;
    private final String model;
    // จำกัดจำนวน request ที่ค้างอยู่ที่ Ollama พร้อมกัน — เต็มแล้วตอบ 503 ทันที ไม่ปล่อยให้ thread ค้างรอ (แต่ละครั้งนานได้ถึง timeout)
    private final Semaphore inFlight;

    public OllamaClient(@Value("${llm.base-url}") String baseUrl,
                         @Value("${llm.model}") String model,
                         @Value("${llm.timeout-ms}") long timeoutMs,
                         @Value("${llm.max-concurrent}") int maxConcurrent) {
        this.model = model;
        this.inFlight = new Semaphore(maxConcurrent);

        Duration timeout = Duration.ofMillis(timeoutMs);
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(timeout);

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    /** เรียก Ollama /api/chat แล้วคืนเฉพาะข้อความที่โมเดลตอบกลับ */
    public String generate(String systemPrompt, String userPayloadJson) {
        if (!inFlight.tryAcquire()) {
            throw new LlmBusyException("All Ollama slots are in use");
        }
        try {
            return callOllama(systemPrompt, userPayloadJson);
        } finally {
            inFlight.release();
        }
    }

    private String callOllama(String systemPrompt, String userPayloadJson) {
        OllamaChatRequest request = new OllamaChatRequest(
                model,
                List.of(
                        new OllamaChatMessage("system", systemPrompt),
                        new OllamaChatMessage("user", userPayloadJson)
                ),
                false,
                Map.of("temperature", 0)
        );

        OllamaChatResponse response;
        try {
            response = restClient.post()
                    .uri("/api/chat")
                    .body(request)
                    .retrieve()
                    .body(OllamaChatResponse.class);
        } catch (RestClientException e) {
            throw new LlmUnavailableException("Ollama request failed", e);
        }

        if (response == null || response.message() == null
                || response.message().content() == null || response.message().content().isBlank()) {
            throw new LlmUnavailableException("Ollama returned an empty/malformed response");
        }

        return response.message().content();
    }
}
