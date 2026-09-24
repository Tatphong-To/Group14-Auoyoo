package com.itproject.backend.llm;

import java.math.BigDecimal;
import java.util.List;

/** payload ที่ส่งให้ LlmNarrationService สำหรับโหมด query และ auto — มีแค่ข้อมูลที่ rule engine ตัดสินใจแล้วเท่านั้น */
public record RecommendationLlmPayload(
        String reason,
        Criteria criteria,
        List<LlmProductFact> products
) {
    public record Criteria(String category, BigDecimal maxPrice) {
    }
}
