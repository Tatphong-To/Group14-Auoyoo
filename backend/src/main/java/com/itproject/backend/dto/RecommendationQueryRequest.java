package com.itproject.backend.dto;

import jakarta.validation.constraints.NotBlank;

public class RecommendationQueryRequest {

    @NotBlank(message = "กรุณาพิมพ์ข้อความที่ต้องการค้นหา")
    private String message;

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
