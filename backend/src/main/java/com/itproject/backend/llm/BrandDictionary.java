package com.itproject.backend.llm;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    // ชื่อรุ่นย่อย/ไลน์สินค้า ไม่ใช่แบรนด์ (ร้านขายภายใต้แบรนด์แม่ เช่น ROG = ASUS) — ห้ามบอกผู้ใช้ว่า "ไม่พบแบรนด์ ROG"
    private static final Set<String> PRODUCT_LINES = Set.of("rog", "predator", "alienware", "surface", "macbook", "ipad", "iphone");

    // คำที่ผู้ใช้มักพิมพ์แทนชื่อแบรนด์ -> ชื่อแบรนด์ที่ใช้แสดง
    private static final Map<String, String> ALIASES = Map.of(
            "macbook", "Apple", "imac", "Apple", "แอปเปิ้ล", "Apple", "แอปเปิล", "Apple",
            "ซัมซุง", "Samsung", "เลอโนโว", "Lenovo", "เอซุส", "Asus", "อัสซุส", "Asus");

    private BrandDictionary() {
    }

    /**
     * แบรนด์ที่ผู้ใช้พิมพ์มาแต่ร้านไม่มีขาย (ไม่อยู่ใน catalogBrands) เช่น "โน้ตบุ๊ค Apple" -> "Apple"
     * คืนค่าว่างถ้าไม่พบแบรนด์ที่รู้จัก หรือแบรนด์นั้นมีในร้านอยู่แล้ว
     */
    static Optional<String> findBrandOutsideCatalog(String message, Collection<String> catalogBrands) {
        Set<String> catalog = new HashSet<>();
        catalogBrands.forEach(b -> catalog.add(b.toLowerCase(Locale.ROOT)));

        List<String> mentioned = new ArrayList<>();
        ALIASES.forEach((alias, brand) -> {
            if (mentions(message, alias)) {
                mentioned.add(brand);
            }
        });
        WELL_KNOWN_BRANDS.stream()
                .filter(b -> !PRODUCT_LINES.contains(b.toLowerCase(Locale.ROOT)))
                .filter(b -> mentions(message, b))
                .forEach(mentioned::add);

        return mentioned.stream()
                .filter(b -> !catalog.contains(b.toLowerCase(Locale.ROOT)))
                .findFirst();
    }

    /** แบรนด์จริงหรือไม่ — scraper ใส่ "Unknown" ให้สินค้าที่ไม่ระบุแบรนด์ (~57% ของสินค้าทั้งหมด) ซึ่งไม่ใช่ชื่อแบรนด์ */
    static boolean isRealBrand(String brand) {
        return brand != null && !brand.isBlank() && !"unknown".equalsIgnoreCase(brand.trim());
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
