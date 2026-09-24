package com.itproject.backend.exception;

/** จำนวน request ที่เรียก Ollama พร้อมกันเต็มแล้ว (llm.max-concurrent) — ตอบ 503 ทันทีแทนการรอคิว */
public class LlmBusyException extends RuntimeException {
    public LlmBusyException(String message) {
        super(message);
    }
}
