package com.itproject.backend.llm;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * แบรนด์ไอทีที่รู้จักทั่วไป (รวมที่ร้านไม่มีขาย เช่น Apple) — ใช้ตรวจว่าคำตอบของ LLM พูดถึงแบรนด์นอกข้อมูลหรือไม่
 * แบรนด์ที่มีใน DB ถูกรวมเพิ่มตอนตรวจอยู่แล้ว รายการนี้ไว้จับแบรนด์ "นอกระบบ" ที่ DB ไม่รู้จัก
 */
final class BrandDictionary {

    static final List<String> WELL_KNOWN_BRANDS = List.of(
            "Apple", "MacBook", "iPad", "iPhone", "Samsung", "Sony", "LG", "Huawei", "Xiaomi", "Toshiba", "Fujitsu",
            "Acer", "Asus", "Dell", "HP", "Lenovo", "MSI", "Gigabyte", "Razer", "Microsoft", "Surface",
            "Logitech", "SteelSeries", "HyperX", "Corsair", "JBL", "Bose", "Sennheiser", "Canon", "Epson", "Brother",
            "AOC", "BenQ", "ViewSonic", "Philips", "Alienware", "Predator", "ROG");

    /**
     * คำในข้อมูลสินค้าที่ "สื่อถึง" แบรนด์นั้นอยู่แล้ว — LLM มักเขียนชื่อเต็มเอง เช่น สเปก "Office 2024 + MS 365"
     * แต่คำตอบเขียน "Microsoft Office" ซึ่งไม่ใช่การแต่งแบรนด์ใหม่ จึงต้องอนุญาต (key เป็นตัวพิมพ์เล็ก)
     */
    private static final Map<String, List<String>> IMPLIED_BY = Map.of(
            "microsoft", List.of("office", "windows", "win 10", "win 11", "ms 365", "ms office"));

    private BrandDictionary() {
    }

    /** payload พูดถึงแบรนด์นี้ ทั้งแบบชื่อตรง ๆ หรือผ่านคำที่สื่อถึงแบรนด์ (IMPLIED_BY) */
    static boolean isCoveredBy(String payload, String brand) {
        if (mentions(payload, brand)) {
            return true;
        }
        return IMPLIED_BY.getOrDefault(brand.toLowerCase(Locale.ROOT), List.of()).stream()
                .anyMatch(term -> mentions(payload, term));
    }

    /** เทียบแบบทั้งคำ ไม่สนตัวพิมพ์ — "HP" จะไม่ไปตรงกับ "php" หรือ "hpx" แต่ตรงกับ "แบรนด์HP" (ภาษาไทยติดกันได้) */
    static boolean mentions(String text, String brand) {
        String b = brand.toLowerCase(Locale.ROOT);
        return Pattern.compile("(?<![a-z0-9])" + Pattern.quote(b) + "(?![a-z0-9])")
                .matcher(text.toLowerCase(Locale.ROOT))
                .find();
    }
}
