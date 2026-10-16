package com.itproject.backend.service;

/**
 * แบรนด์ที่ใช้แสดงมาจากคอลัมน์ products.display_brand (migration 014) ซึ่ง scraper คำนวณไว้แล้ว:
 * แบรนด์ที่ร้านระบุ > แบรนด์ที่หาจากชื่อสินค้า > "Unknown" — ตัวหาแบรนด์อยู่ที่ scraper/processing/brand_resolver.py ที่เดียว
 * ที่นี่เหลือแค่ตัวช่วยตรวจว่าเป็นชื่อแบรนด์จริงหรือไม่ (หน้าเว็บแสดง "ไม่ระบุแบรนด์" แทน Unknown)
 */
public final class BrandResolver {

    public static final String UNKNOWN = "Unknown";

    private BrandResolver() {
    }

    public static boolean isKnown(String brand) {
        return brand != null && !brand.isBlank() && !UNKNOWN.equalsIgnoreCase(brand.trim());
    }
}
