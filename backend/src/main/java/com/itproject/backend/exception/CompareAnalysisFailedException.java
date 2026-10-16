package com.itproject.backend.exception;

/** 502 — AI วิเคราะห์/ตอบคำถามหน้าเปรียบเทียบไม่สำเร็จหลังลองซ้ำแล้ว (ตอบผิดโครง หรือ Ollama ล้ม) */
public class CompareAnalysisFailedException extends RuntimeException {
    public CompareAnalysisFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
