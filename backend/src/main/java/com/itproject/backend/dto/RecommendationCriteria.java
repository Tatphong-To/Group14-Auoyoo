package com.itproject.backend.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * เงื่อนไขที่ backend ใช้ค้นสินค้าจริงในข้อความล่าสุดของแชท AI แนะนำสินค้า
 * response ส่งกลับไปให้หน้าแชทเก็บไว้ แล้วหน้าแชทส่งกลับมาเป็น context ของข้อความถัดไป (ถามต่อ "งบไม่เกิน 2000" ก็ยังเป็นหมวดเดิม)
 * ค่าที่ส่งกลับมาจาก client ถูกตรวจกับข้อมูลจริงอีกครั้งใน RecommendationContextResolver ก่อนใช้เสมอ
 *
 * @param persona  ชื่อ RecommendationQueryParser.Persona (เช่น "PROGRAMMER") หรือ null — เก็บไว้แม้หมวดนั้นยังไม่มีเกณฑ์จัดลำดับ
 * @param features ชื่อ ProductFeature ที่ใช้จัดอันดับ (เช่น ["GAMING"]) หรือ null — ข้อความถัดไปที่ไม่บอกคุณสมบัติใช้ชุดเดิมต่อ
 */
public record RecommendationCriteria(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                                     String persona, List<String> features) {

    public RecommendationCriteria(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand, String persona) {
        this(category, minPrice, maxPrice, brand, persona, null);
    }

    public RecommendationCriteria(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand) {
        this(category, minPrice, maxPrice, brand, null, null);
    }
}
