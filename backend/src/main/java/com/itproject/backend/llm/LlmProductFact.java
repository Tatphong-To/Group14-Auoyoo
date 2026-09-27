package com.itproject.backend.llm;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.itproject.backend.dto.ProductResponse;

import java.math.BigDecimal;

/**
 * ข้อมูลสินค้าแบบย่อ เฉพาะฟิลด์ที่จำเป็นสำหรับให้ LLM เรียบเรียงคำอธิบาย — ไม่ใช้ entity/ProductResponse เต็มรูปแบบ
 * ฟิลด์ที่เป็น null ไม่ถูกส่งเข้า prompt เลย — ไม่ให้ LLM เห็น "brand": null แล้วเขียนว่า "แบรนด์ null/ไม่ระบุ"
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LlmProductFact(
        String productName,
        String brand,
        String category,
        BigDecimal priceMin,
        BigDecimal priceMax,
        String specification
) {
    public static LlmProductFact from(ProductResponse p) {
        // "Unknown" = scraper ไม่รู้แบรนด์ ไม่ใช่ชื่อแบรนด์ — ไม่ส่งเข้า prompt ไม่งั้น LLM เขียน "แบรนด์ Unknown"
        String brand = BrandDictionary.isRealBrand(p.getBrand()) ? p.getBrand() : null;
        return new LlmProductFact(p.getProductName(), brand, p.getCategory(),
                p.getPriceMin(), p.getPriceMax(), p.getSpecification());
    }
}
