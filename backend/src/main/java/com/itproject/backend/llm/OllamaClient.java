package com.itproject.backend.llm;

import com.itproject.backend.exception.LlmBusyException;
import com.itproject.backend.exception.LlmUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger log = LoggerFactory.getLogger(OllamaClient.class);

    private final String model;
    // เพดานจำนวนโทเคนของคำตอบ (Ollama option num_predict) กันคำตอบยาวเกินและกินเวลาเครื่อง
    private final int numPredict;
    // ให้ Ollama ถือโมเดลไว้ในหน่วยความจำนานขึ้น (ค่าเริ่มต้นของ Ollama 5m) — กันคำขอแรกหลังเงียบไปช้าเพราะต้องโหลดโมเดลใหม่
    private final String keepAlive;
    // ส่ง "think" ไปทุกครั้ง — โมเดลที่คิดเป็นค่าเริ่มต้น (เช่น qwen3.5) จะเอาโทเคนทั้ง num_predict ไปคิดจนคำตอบว่าง
    // โมเดลที่ไม่มีโหมดคิด (qwen2.5) รับ think:false ได้ปกติ
    private final boolean think;
    // จำกัดจำนวน request ที่ค้างอยู่ที่ Ollama พร้อมกัน — เต็มแล้วตอบ 503 ทันที ไม่ปล่อยให้ thread ค้างรอ (แต่ละครั้งนานได้ถึง timeout)
    private final Semaphore inFlight;

    public OllamaClient(@Value("${llm.base-url}") String baseUrl,
                         @Value("${llm.model}") String model,
                         @Value("${llm.timeout-ms}") long timeoutMs,
                         @Value("${llm.max-concurrent}") int maxConcurrent,
                         @Value("${llm.num-predict}") int numPredict,
                         @Value("${llm.keep-alive}") String keepAlive,
                         @Value("${llm.think}") boolean think) {
        this.model = model;
        this.think = think;
        this.numPredict = numPredict;
        this.keepAlive = keepAlive;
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
                Map.of("temperature", 0, "num_predict", numPredict),
                keepAlive,
                think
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
        String content = response.message().content();
        if ("length".equals(response.doneReason())) {
            log.warn("Ollama response was cut at llm.num-predict={} tokens — consider raising it", numPredict);
            return dropUnfinishedLastLine(content);
        }
        return content;
    }

    /** คำตอบที่ถูกตัดกลางคัน: ทิ้งบรรทัดสุดท้ายที่ยังไม่จบ ผู้ใช้จะไม่เห็นประโยคขาดกลางคำ (ถ้ามีบรรทัดเดียวก็คืนทั้งหมด) */
    static String dropUnfinishedLastLine(String content) {
        int lastNewline = content.stripTrailing().lastIndexOf('\n');
        return lastNewline > 0 ? content.substring(0, lastNewline).stripTrailing() : content;
    }
}
