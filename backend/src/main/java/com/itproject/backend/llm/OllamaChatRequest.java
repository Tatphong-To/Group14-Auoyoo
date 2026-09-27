package com.itproject.backend.llm;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/** keepAlive = เวลาที่ Ollama ถือโมเดลไว้ในหน่วยความจำหลังคำขอนี้ เช่น "30m" (ค่าเริ่มต้นของ Ollama คือ 5m) */
public record OllamaChatRequest(
        String model,
        List<OllamaChatMessage> messages,
        boolean stream,
        Map<String, Object> options,
        @JsonProperty("keep_alive") String keepAlive,
        boolean think
) {
}
