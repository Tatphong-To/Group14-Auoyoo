package com.itproject.backend.llm;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;

/** payload ที่ส่งให้ LlmNarrationService สำหรับโหมด query และ auto — มีแค่ข้อมูลที่ rule engine ตัดสินใจแล้วเท่านั้น */
public record RecommendationLlmPayload(
        String reason,
        Criteria criteria,
        List<LlmProductFact> products
) {
    // ฟิลด์ที่ไม่ได้ใช้กรองไม่ส่งเข้า prompt (เหมือน LlmProductFact) — ไม่ให้ LLM เห็น "brand": null แล้วเขียนถึง
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Criteria(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand) {
    }
}
