package com.itproject.backend.llm;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.itproject.backend.dto.ProductResponse;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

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
        String specification,
        /** คุณสมบัติที่ผู้ใช้ขอและสินค้านี้ตรง (โค้ดคำนวณจากชื่อ + สเปก — FeatureRanker) null = ไม่ได้ขอคุณสมบัติ */
        List<String> matchedFeatures
) {

    public LlmProductFact(String productName, String brand, String category, BigDecimal priceMin, BigDecimal priceMax,
                          String specification) {
        this(productName, brand, category, priceMin, priceMax, specification, null);
    }

    public LlmProductFact withMatchedFeatures(List<String> features) {
        return new LlmProductFact(productName, brand, category, priceMin, priceMax, specification, features);
    }

    // "Office 2024 + MS 365 Basic (1Y)" — (1Y) คืออายุสมาชิก Microsoft 365 แต่ LLM อ่านเป็น "รับประกัน 1 ปี" (พบในรอบเทียบโมเดล)
    // พบใน DB 5 รูปแบบ ทั้งหมดเป็นโน้ตบุ๊ก: "MS 365 Basic (1Y)", "MS365 Basic (1Y)", "MS 365 (1Y)", "MS Basic (1Y)"
    private static final Pattern MS_SUBSCRIPTION_YEARS =
            Pattern.compile("(?i)(\\bMS(?![a-z])\\s*(?:365)?[^/|()]{0,20}?)\\s*\\((\\d+)\\s*Y\\)"); // "MSI ... (2Y)" ไม่ใช่

    public static LlmProductFact from(ProductResponse p) {
        // "Unknown" = scraper ไม่รู้แบรนด์ ไม่ใช่ชื่อแบรนด์ — ไม่ส่งเข้า prompt ไม่งั้น LLM เขียน "แบรนด์ Unknown"
        String brand = BrandDictionary.isRealBrand(p.getBrand()) ? p.getBrand() : null;
        return new LlmProductFact(p.getProductName(), brand, p.getCategory(),
                p.getPriceMin(), p.getPriceMax(), clarifySubscriptionTerms(p.getSpecification()));
    }

    /** "(1Y)" หลัง MS 365 -> "(สมาชิก 1 ปี)" — แก้เฉพาะข้อความที่ส่งให้ LLM หน้าเว็บยังแสดงสเปกเดิม */
    static String clarifySubscriptionTerms(String specification) {
        if (specification == null) {
            return null;
        }
        return MS_SUBSCRIPTION_YEARS.matcher(specification).replaceAll("$1 (สมาชิก $2 ปี)");
    }
}
