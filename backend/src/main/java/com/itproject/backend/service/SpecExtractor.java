package com.itproject.backend.service;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * แกะ RAM (GB) และระดับการ์ดจอแยกจากข้อความสเปก/ชื่อสินค้า — ใช้จัดลำดับสินค้าตามอาชีพ (ไม่ใช่ตัวกรอง)
 * DB ไม่มีคอลัมน์สเปกแยก ทุกอย่างอยู่ใน products.specification เป็นข้อความเดียว รูปแบบต่างกันตามร้าน:
 * Banana "16.0 inch | CPU | 16GB | 512GB SSD | GPU", Advice "... / 16GB DDR5 / ...",
 * JIB "16GB (16GBx1) DDR5 4800 | ..." และ Computer Set ของ JIB ที่สเปกอยู่ในชื่อ ("... / RTX5060 8GB / B650 / 32GB DDR5 / ...")
 * แต่ละฟิลด์หาจากสเปกก่อน ไม่เจอค่อยหาจากชื่อสินค้า
 */
public final class SpecExtractor {

    /** ramGb = null ถ้าหาไม่เจอ, gpuTier 0 = ไม่มีการ์ดจอแยก (ออนบอร์ด) หรือไม่มีข้อมูล, 1-5 = ระดับการ์ดจอแยก */
    public record ProductSpec(Integer ramGb, int gpuTier) {
    }

    public static final int NO_DISCRETE_GPU = 0;
    // การ์ดจอแยกที่ไม่อยู่ในตาราง — อย่างน้อยก็เป็นการ์ดแยก ให้ระดับต่ำสุดไว้ก่อน
    private static final int UNKNOWN_DISCRETE_TIER = 1;

    private static final int MIN_RAM_GB = 2;
    private static final int MAX_RAM_GB = 256;

    // เรียงจากรูปแบบที่เจาะจงสุด — ต้องมี DDR ตามหลัง (หรือมีป้าย RAM) เพื่อไม่ให้จับ VRAM "RTX5060 8GB" หรือ SSD "512GB"
    private static final Pattern[] RAM_PATTERNS = {
            // "RAM: 32GB DDR5-6000", "RAM : 4GB DDR4"
            Pattern.compile("(?i)\\bRAM\\s*(?::\\s*)?(\\d{1,3})\\s*GB"),
            // "16GB DDR5", "16GB LPDDR5X", "32GB (16GBx2) DDR4", "8GB (1x8GB) DDR4", "16GB Soldered DDR4", "16GB SODIMM DDR5",
            // "32GB (16GBx2) CSODIMM DDR5", "16GB LPCAMM2 LPDDR5X", "16GB LPDD4X" (ร้านพิมพ์ผิด)
            // DDR ต้องตามหลัง GB ทันที (มีได้แค่คำคั่นข้างบน) — "8GB GDDR6" ของการ์ดจอจึงไม่ถูกนับเป็น RAM
            Pattern.compile("(?i)(?<![\\dx])(\\d{1,3})\\s*GB\\s*"
                    + "(?:\\(\\s*(?:\\d+\\s*GB\\s*x\\s*\\d+|\\d+\\s*x\\s*\\d+\\s*GB)\\s*\\)\\s*)?"
                    + "(?:(?:Soldered|C?SODIMM|LPCAMM2|On\\s*board)\\s*)*(?:LP)?DDR?\\d"),
            // "16GB RAM"
            Pattern.compile("(?i)(?<![\\dx])(\\d{1,3})\\s*GB\\s+RAM\\b"),
            // Banana ช่องที่ 3 ไม่มีป้าย: "Intel Core 5 120U | 16GB | 512GB SSD" — ตรวจแล้วรูปแบบนี้เป็น RAM ทุกตัวใน DB
            Pattern.compile("(?i)\\|\\s*(\\d{1,3})\\s*GB\\s*\\|"),
    };

    // "RTX 5060 Ti", "RTX5060TI", "GeForce RTX PRO 6000", "Radeon RX 9060 XT", "RX9070GRE", "Arc B580", "MX550"
    private static final Pattern GPU_MODEL = Pattern.compile(
            "(?i)(?<![A-Z0-9])(RTX|GTX|MX|RX|ARC\\s*[AB])\\s*(?:-\\s*)?(PRO\\s*)?(\\d{3,4})\\s*(TI|SUPER|XTX|XT|GRE|M)?(?![A-Z0-9])");

    /**
     * ระดับการ์ดจอแยก (key = ชื่อรุ่น normalize แล้ว: ตัวพิมพ์เล็ก ไม่มีช่องว่าง) — รุ่นที่เจอจริงใน DB (ตรวจ 2026-09-28)
     * 1 เริ่มต้น, 2 เริ่มต้น-กลาง, 3 กลาง (ตัดต่อวิดีโอได้), 4 กลาง-สูง, 5 สูง/เวิร์กสเตชัน
     * ใช้ชื่อรุ่นอย่างเดียว ไม่แยกรุ่นโน้ตบุ๊ก (แรงน้อยกว่ารุ่นตั้งโต๊ะชื่อเดียวกัน) — พอสำหรับจัดลำดับแบบหยาบ
     */
    private static final Map<String, Integer> GPU_TIERS = Map.ofEntries(
            Map.entry("mx450", 1), Map.entry("mx550", 1), Map.entry("mx570", 1),
            Map.entry("gtx1050ti", 1), Map.entry("gtx1650", 1),
            Map.entry("rtx3050", 1), Map.entry("rtx3050ti", 1),
            Map.entry("rtx500", 1), Map.entry("rtxpro500", 1),
            Map.entry("rx6500xt", 1),
            Map.entry("gtx1660super", 2),
            Map.entry("rtx3060", 2), Map.entry("rtx4050", 2), Map.entry("rtx5050", 2),
            Map.entry("rx7600", 2),
            Map.entry("rtx3060ti", 3), Map.entry("rtx4060", 3), Map.entry("rtx5060", 3),
            Map.entry("rtxpro2000", 3),
            Map.entry("rx7700xt", 3), Map.entry("rx9060xt", 3),
            Map.entry("rx9600xt", 3), // ร้านพิมพ์ผิดจาก 9060 XT
            Map.entry("arcb580", 3),
            Map.entry("rtx4060ti", 4), Map.entry("rtx5060ti", 4), Map.entry("rtx4070", 4), Map.entry("rtx5070", 4),
            Map.entry("rtxpro4000", 4),
            Map.entry("rx9070gre", 4),
            Map.entry("rtx4070ti", 5), Map.entry("rtx5070ti", 5), Map.entry("rtx4080", 5), Map.entry("rtx5080", 5),
            Map.entry("rtx4090", 5), Map.entry("rtx5090", 5),
            Map.entry("rtx5000", 5), Map.entry("rtxpro4500", 5), Map.entry("rtxpro5000", 5), Map.entry("rtxpro6000", 5),
            Map.entry("rx9070xt", 5),
            // การ์ดจอออนบอร์ดที่ชื่อคล้ายการ์ดแยก (Intel Core Ultra series 3)
            Map.entry("arcb390", NO_DISCRETE_GPU), Map.entry("arcb370", NO_DISCRETE_GPU)
    );

    private SpecExtractor() {
    }

    public static ProductSpec extract(String productName, String specification) {
        Integer ram = findRam(specification).or(() -> findRam(productName)).orElse(null);
        int gpu = gpuTier(specification);
        if (gpu == NO_DISCRETE_GPU) {
            gpu = gpuTier(productName);
        }
        return new ProductSpec(ram, gpu);
    }

    static Optional<Integer> findRam(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        for (Pattern p : RAM_PATTERNS) {
            Matcher m = p.matcher(text);
            while (m.find()) {
                int gb = Integer.parseInt(m.group(1));
                if (gb >= MIN_RAM_GB && gb <= MAX_RAM_GB) {
                    return Optional.of(gb);
                }
            }
        }
        return Optional.empty();
    }

    /** ระดับสูงสุดของการ์ดจอที่พบในข้อความ (สเปกโน้ตบุ๊กมักมีทั้งออนบอร์ดและการ์ดแยก) */
    static int gpuTier(String text) {
        if (text == null || text.isBlank()) {
            return NO_DISCRETE_GPU;
        }
        int best = NO_DISCRETE_GPU;
        Matcher m = GPU_MODEL.matcher(text);
        while (m.find()) {
            String key = (m.group(1) + (m.group(2) != null ? "pro" : "") + m.group(3)
                    + (m.group(4) != null ? m.group(4) : "")).replaceAll("\\s", "").toLowerCase();
            best = Math.max(best, tierOf(key));
        }
        return best;
    }

    private static int tierOf(String key) {
        Integer tier = GPU_TIERS.get(key);
        if (tier != null) {
            return tier;
        }
        // MX / Arc ที่ไม่รู้จัก: ส่วนใหญ่เป็นของอื่น (SSD Crucial MX500) หรือออนบอร์ด (Intel Arc 140V) — ไม่นับ
        return key.startsWith("mx") || key.startsWith("arc") ? NO_DISCRETE_GPU : UNKNOWN_DISCRETE_TIER;
    }
}
