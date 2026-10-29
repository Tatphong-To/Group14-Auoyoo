package com.itproject.backend.dto;

import jakarta.validation.constraints.NotBlank;

public class RecommendationQueryRequest {

    @NotBlank(message = "กรุณาพิมพ์ข้อความที่ต้องการค้นหา")
    private String message;

    // เงื่อนไขจาก response ก่อนหน้าในแชทเดียวกัน — ไม่บังคับ (ข้อความแรกของแชท / เริ่มแชทใหม่ = null)
    private RecommendationCriteria context;

    // รหัสแชทที่หน้าเว็บสุ่มตอนเริ่มแชท — ผู้ที่ล็อกอินจะถูกเก็บบทสนทนาไว้อ่านย้อนหลังที่หน้า /history (ไม่บังคับ)
    private String chatId;

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public RecommendationCriteria getContext() { return context; }
    public void setContext(RecommendationCriteria context) { this.context = context; }

    public String getChatId() { return chatId; }
    public void setChatId(String chatId) { this.chatId = chatId; }
}
