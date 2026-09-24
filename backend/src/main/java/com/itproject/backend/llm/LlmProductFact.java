package com.itproject.backend.llm;

import com.itproject.backend.dto.ProductResponse;

import java.math.BigDecimal;

/** ข้อมูลสินค้าแบบย่อ เฉพาะฟิลด์ที่จำเป็นสำหรับให้ LLM เรียบเรียงคำอธิบาย — ไม่ใช้ entity/ProductResponse เต็มรูปแบบ */
public record LlmProductFact(
        String productName,
        String brand,
        String category,
        BigDecimal priceMin,
        BigDecimal priceMax,
        String specification
) {
    public static LlmProductFact from(ProductResponse p) {
        return new LlmProductFact(p.getProductName(), p.getBrand(), p.getCategory(),
                p.getPriceMin(), p.getPriceMax(), p.getSpecification());
    }
}
