package com.itproject.backend.llm;

import com.itproject.backend.exception.LlmBusyException;
import com.itproject.backend.exception.LlmUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.concurrent.TimeUnit;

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
    // จำกัดจำนวน request ที่ค้างอยู่ที่ Ollama พร้อมกัน — เต็มแล้วให้รอคิว (ตามลำดับที่มา) ได้ไม่เกิน queueWaitMs แล้วค่อยตอบ 503
    // เดิมปฏิเสธทันที: 5 คนถามพร้อมกัน 3 คนได้ "ระบบกำลังยุ่ง" ทั้งที่รออีกไม่กี่วินาทีก็ได้คิว
    private final Semaphore inFlight;
    private final long queueWaitMs;
    // llm.enabled=false (เช่น VPS ที่ไม่มี Ollama) -> ไม่ยิงเครือข่ายเลย ตอบ LlmUnavailableException ทันที
    // inject แบบ field เพื่อให้เทสต์ที่ new OllamaClient(...) เองยังได้ค่าเปิดตามเดิม
    @Value("${llm.enabled:true}")
    private boolean enabled = true;

    /** connect timeout = read timeout (พฤติกรรมเดิม) — ใช้ในเทสต์ */
    public OllamaClient(String baseUrl, String model, long timeoutMs, int maxConcurrent, int numPredict,
                        String keepAlive, boolean think, long queueWaitMs) {
        this(baseUrl, model, timeoutMs, timeoutMs, maxConcurrent, numPredict, keepAlive, think, queueWaitMs);
    }

    /**
     * connectTimeoutMs แยกจาก timeoutMs: Ollama อยู่คนละเครื่อง (เช่น โน้ตบุ๊กผ่าน Tailscale) แล้วเครื่องปิด
     * -> ต่อไม่ติดภายในไม่กี่วินาทีแล้วตอบ/ใช้ข้อความแม่แบบ ไม่ต้องรอ 120 วิ (หน้าเปรียบเทียบลองซ้ำ 2 รอบ = 240 วิ เกิน timeout ของ frontend)
     */
    @Autowired
    public OllamaClient(@Value("${llm.base-url}") String baseUrl,
                         @Value("${llm.model}") String model,
                         @Value("${llm.timeout-ms}") long timeoutMs,
                         @Value("${llm.connect-timeout-ms}") long connectTimeoutMs,
                         @Value("${llm.max-concurrent}") int maxConcurrent,
                         @Value("${llm.num-predict}") int numPredict,
                         @Value("${llm.keep-alive}") String keepAlive,
                         @Value("${llm.think}") boolean think,
                         @Value("${llm.queue-wait-ms}") long queueWaitMs) {
        this.model = model;
        this.think = think;
        this.numPredict = numPredict;
        this.keepAlive = keepAlive;
        this.inFlight = new Semaphore(maxConcurrent, true);
        this.queueWaitMs = queueWaitMs;

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(timeoutMs));

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    /** เรียก Ollama /api/chat แล้วคืนเฉพาะข้อความที่โมเดลตอบกลับ */
    public String generate(String systemPrompt, String userPayloadJson) {
        return generate(systemPrompt, userPayloadJson, null);
    }

    /** เหมือน generate แต่บังคับให้โมเดลตอบเป็น JSON (Ollama format=json) — ผู้เรียกยังต้องตรวจโครงสร้างเอง */
    public String generateJson(String systemPrompt, String userPayloadJson) {
        return generate(systemPrompt, userPayloadJson, "json");
    }

    /** true = ปิด LLM ไว้ (ถามแบบกลับด้าน เพื่อให้ mock ของ Mockito ที่คืน false เป็นค่าเริ่มต้น = เปิดตามเดิม) */
    public boolean isDisabled() {
        return !enabled;
    }

    private String generate(String systemPrompt, String userPayloadJson, String format) {
        if (!enabled) {
            throw new LlmUnavailableException("LLM is disabled (llm.enabled=false)");
        }
        try {
            if (!inFlight.tryAcquire(queueWaitMs, TimeUnit.MILLISECONDS)) {
                throw new LlmBusyException("All Ollama slots are in use (waited " + queueWaitMs + " ms)");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmBusyException("Interrupted while waiting for an Ollama slot");
        }
        try {
            return callOllama(systemPrompt, userPayloadJson, format);
        } finally {
            inFlight.release();
        }
    }

    private String callOllama(String systemPrompt, String userPayloadJson, String format) {
        OllamaChatRequest request = new OllamaChatRequest(
                model,
                List.of(
                        new OllamaChatMessage("system", systemPrompt),
                        new OllamaChatMessage("user", userPayloadJson)
                ),
                false,
                Map.of("temperature", 0, "num_predict", numPredict),
                keepAlive,
                think,
                format
        );

        OllamaChatResponse response;
        try {
            response = restClient.post()
                    .uri("/api/chat")
                    .body(request)
                    .retrieve()
                    .body(OllamaChatResponse.class);
        } catch (RestClientException e) {
            // รวมกรณี Ollama ตอบ JSON เสีย (RestClient ห่อ parse error เป็น RestClientException ให้แล้ว)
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
