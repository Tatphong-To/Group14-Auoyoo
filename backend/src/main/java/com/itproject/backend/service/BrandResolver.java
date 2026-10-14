package com.itproject.backend.service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * หาแบรนด์จากชื่อสินค้า สำหรับสินค้าที่ร้านไม่ระบุแบรนด์ (scraper ใส่ "Unknown" — สินค้า JIB ทั้งหมด)
 * ใช้ตอนแสดงผลเท่านั้น ไม่แก้ข้อมูลใน DB
 *
 * วิธี: ตัดคำนำหน้าประเภทสินค้า เช่น "VGA (การ์ดแสดงผล)" ออก แล้ว
 *  1) คำแรก (หรือ 2 คำแรก เช่น "COOLER MASTER") ตรงกับรายชื่อแบรนด์ -> ใช้เลย
 *  2) ไม่ตรง -> หาแบรนด์ที่ปรากฏเป็นคำเต็มที่ไหนก็ได้ในชื่อ เอาตัวที่อยู่ซ้ายสุด
 *     (เช่น "RAM DDR5(5600) 32GB KINGSTON FURY") แต่ข้ามแบรนด์ที่เป็นคำทั่วไป (NEXT, SMILE, ...) เพราะจับผิดง่าย
 * หาไม่เจอ -> คืนค่าเดิม ("Unknown") หน้าเว็บแสดง "ไม่ระบุแบรนด์"
 */
public final class BrandResolver {

    public static final String UNKNOWN = "Unknown";

    /**
     * แบรนด์ที่รู้จัก = แบรนด์ที่ร้าน Advice/Banana ระบุไว้ใน DB + แบรนด์ที่พบเป็นคำแรกในชื่อสินค้า JIB
     * เขียนตามที่ใช้แสดง (ส่วนใหญ่ตัวใหญ่ตามที่ร้านเก็บ)
     */
    static final List<String> KNOWN = List.of(
            // ---- จาก DB (Advice/Banana) ----
            "ACER", "ACS", "ADATA", "AEROCOOL", "AFOX", "AFTERSHOKZ", "AJAZZ", "AMD", "ANITECH", "ANKER", "ANTEC", "AOC",
            "APACER", "ARCTIC", "ASROCK", "ASUS", "AUKEY", "AULA", "BAMBU LAB", "BASEUS", "BAZIC", "BEATS", "BELKIN", "BENQ",
            "BE QUIET", "BETENO", "BEYERDYNAMIC", "BIOSTAR", "BLACKBERRY", "BLUE BOX", "BOSE", "BOWERS & WILKINS", "BROTHER",
            "B&W", "CANON", "CHEERDOTS", "CIPHER LAB", "CLEER", "COLORFUL", "COMMY", "COOLER MASTER", "CORSAIR", "CREALITY",
            "CREATIVE", "DAHUA", "DEEPCOOL", "DEFUNC", "DELI", "DELL", "DTECH", "EGA", "EINAREX", "ELOOP", "ENERGEA",
            "EPSON", "FANTECH", "FUJIFILM", "FYNX", "GALAX", "GAMEMAX", "GCONIC", "GIGABYTE", "G.SKILL", "HAVIT",
            "HIKSEMI", "HONEYWELL", "HP", "HPRT", "HUAWEI", "HUNTKEY", "HYNIX", "HYPERX", "HYTE", "ID-COOLING", "IMIN", "IMOO",
            "INNO3D", "INTEK", "INTEL", "ITSONAS", "JBL", "JLAB", "JONSBO", "JOYROOM", "KINGBANK", "KINGSTON", "KLEVV",
            "LEADTEK", "LENOVO", "LEXAR", "LEXMARK", "LG", "LOGITECH", "LONGWELL", "MAGICTECH", "MARSHALL", "MATICA",
            "MICROSOFT", "MOFII", "MONTECH", "MSI", "NUBWO", "NVIDIA", "NZXT", "OCYPUS", "OKER", "OKI", "OLESSON",
            "ONIKUMA", "OPPO", "ORSEN", "PADMATE", "PALIT", "PANTUM", "PHILIPS", "PISEN", "POWER COLOR", "QPLUS", "RAPOO",
            "RAZER", "REALME", "REMAX", "RICOH", "ROCKETEK", "SAMSUNG", "SAPPHIRE", "SEGOTEP", "SENNHEISER", "SHOKZ", "SIGNO",
            "SILVERSTONE", "SKULLCANDY", "SONY", "SOUNDCORE", "SUDIO", "SVOA", "TAZATA", "TECHPRO", "T-FORCE", "THERMALTAKE",
            "THREEBOY", "TIMEKETTLE", "TRANSCEND", "TRYX", "TSC", "TSUNAMI", "UGREEN", "UVOLT", "VENTION", "VIAIM",
            "VIEWSONIC", "VIKINGS", "VOLTME", "VPOS", "WEKOME", "WJCOOLMAN", "XIAOMI", "XIGMATEK", "XPRINTER", "YEALINK",
            "ZALMAN", "ZEBRA", "ZIRCON", "ZOTAC",
            // ---- แบรนด์ที่พบในชื่อสินค้า JIB แต่ร้านอื่นไม่มี ----
            "1MORE", "1STPLAYER", "ACOME", "ALIENWARE", "ARROW-X", "AVERMEDIA", "B&O", "CEFLAR", "CHERRY", "COUGAR", "CRUCIAL",
            "D-POWER", "DAREU", "DIVOOM", "EARFUN", "EDIFIER", "EIZO", "EKONTA", "ELAC", "ERGONOZ", "FIFINE", "FIIO", "FSP",
            "GAMDIAS", "GAMEN", "GAMER STORM", "GENIUS", "GLORIOUS", "GRAVASTAR", "HIFUTURE", "IINVICTOR", "IKARAO", "INNERGIE",
            "IPASON", "JABRA", "KEYCHRON", "KINGMAX", "KREAFUNK", "LIAN LI", "MAONO", "MICROLAB", "MICROPACK", "MISTEL",
            "MYFIRST", "NEOLUTION", "NUPHY", "ORICO", "PNY", "POWERCOLOR", "PROMATE", "PULSAR", "REDMI", "REDRAGON",
            "ROYAL KLUDGE", "S-GEAR", "SAAG", "SARU", "SEAGATE", "SHARP", "SIMGOT", "SKYWORTH", "SNOWSKY", "SOUNDPEATS",
            "STEELSERIES", "SUPER FLOWER", "SYNDOME", "TARGUS", "THERMALRIGHT", "TRONSMART", "TURTLE BEACH", "ULTIMATE EARS",
            "UNITEK", "VEGER", "VEXXO", "VICTROLA", "VORTEX", "WD", "XPG", "XTRFY", "YOOKIE", "ZOWIE", "PATRIOT", "OCPC",
            "FORMULA V", "ICONN", "ROBOT", "HOSHI", "ADDLINK", "NANO", "ADV",
            // ---- แบรนด์ที่เป็นคำทั่วไป (ใช้ได้เฉพาะเมื่อเป็นคำแรกหลังประเภทสินค้า ดู AMBIGUOUS) ----
            "BETTER", "ELEMENT", "FOX", "HANA", "MAG", "MAXX", "MELON", "MONDO", "MONSTER", "NEXT", "NOVORA", "SCR", "SMILE",
            "SOUL", "SURFACE", "VT", "WHY");

    /** ชื่อแบรนด์ที่เป็นคำทั่วไป/สั้น — เชื่อเฉพาะเมื่ออยู่ต้นชื่อ ("MOUSE (เมาส์) NEXT ...") ไม่ค้นกลางชื่อ */
    static final Set<String> AMBIGUOUS = Set.of("BETTER", "ELEMENT", "FOX", "HANA", "MAG", "MAXX", "MELON", "MONDO", "MONSTER",
            "NEXT", "NOVORA", "SCR", "SMILE", "SOUL", "SURFACE", "VT", "WHY", "ARCTIC", "CREATIVE", "TSUNAMI", "COLORFUL",
            "BLUE BOX", "SHARP", "VORTEX", "PULSAR", "SAAG", "ELAC", "ULTIMATE EARS", "MI", "WD", "LG", "HP", "ROBOT", "NANO", "ADV");

    /** สะกดต่าง/สะกดผิดในชื่อสินค้า -> ชื่อที่ใช้แสดง */
    private static final List<String[]> ALIASES = List.of(
            new String[]{"TRGUS", "TARGUS"}, new String[]{"THERMALTAK", "THERMALTAKE"}, new String[]{"MI", "XIAOMI"},
            new String[]{"BOWERS &", "BOWERS & WILKINS"}, new String[]{"WESTERN DIGITAL", "WD"},
            new String[]{"ARROW X", "ARROW-X"}, new String[]{"TRIDENT Z5", "G.SKILL"}, new String[]{"COOLER MWE", "COOLER MASTER"},
            new String[]{"NOTEPAL", "COOLER MASTER"});

    /** คอมประกอบของร้านเอง ("COMPUTER SET JIB MARU-...", "Computer Set intel #i428") — ไม่มีแบรนด์ คำว่า intel/AMD คือแพลตฟอร์ม */
    private static final Pattern COMPUTER_SET = Pattern.compile("(?i)computer\s+set");
    /** ส่วนหลัง " - " มักเป็นสเปก/สี (เช่น "PATRIOT VIPER VENOM DDR5 - AMD EXPO INTEL XMP") ไม่ใช่แบรนด์ */
    private static final Pattern TAIL = Pattern.compile("\s+-\s+.*$");

    /** "VGA (การ์ดแสดงผล) " / "WIRELESS MOUSE (เมาส์ไร้สาย) " — คำนำหน้าประเภทสินค้าของ JIB (วงเล็บมีภาษาไทย) */
    private static final Pattern TYPE_PREFIX = Pattern.compile("^[^(]*\\([^)]*[\\u0E00-\\u0E7F][^)]*\\)\\s*");

    /** เรียงจากยาวไปสั้น — "COOLER MASTER" ต้องถูกลองก่อน "COOLER" */
    private static final List<Entry> ENTRIES = Stream.concat(
                    KNOWN.stream().map(b -> new Entry(b, b)),
                    ALIASES.stream().map(a -> new Entry(a[0], a[1])))
            .sorted(Comparator.comparingInt((Entry e) -> e.word().length()).reversed())
            .toList();

    private record Entry(String word, String brand) {
        Pattern pattern() {
            return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        }
    }

    private static final List<Compiled> COMPILED = ENTRIES.stream().map(e -> new Compiled(e, e.pattern())).toList();

    private record Compiled(Entry entry, Pattern pattern) {
    }

    private BrandResolver() {
    }

    public static boolean isKnown(String brand) {
        return brand != null && !brand.isBlank() && !UNKNOWN.equalsIgnoreCase(brand.trim());
    }

    /** แบรนด์ที่ใช้แสดง: แบรนด์ที่ร้านระบุ > แบรนด์จากชื่อสินค้า > ค่าเดิม (Unknown/null) */
    public static String resolve(String brand, String productName) {
        if (isKnown(brand)) {
            return brand;
        }
        String found = fromName(productName);
        return found != null ? found : brand;
    }

    /** หาแบรนด์จากชื่อสินค้า ไม่เจอ = null */
    public static String fromName(String productName) {
        if (productName == null || productName.isBlank()) {
            return null;
        }
        if (COMPUTER_SET.matcher(productName).find()) {
            return null;
        }
        String rest = TYPE_PREFIX.matcher(productName).replaceFirst("").trim();
        // 1) ต้นชื่อ (หลังตัดประเภทสินค้า) — เชื่อได้มากที่สุด รวมแบรนด์ที่เป็นคำทั่วไป
        for (Compiled c : COMPILED) {
            Matcher m = c.pattern().matcher(rest);
            if (m.find() && m.start() == 0) {
                return c.entry().brand();
            }
        }
        // 2) ที่ไหนก็ได้ในชื่อ (ก่อน " - ") เอาตัวซ้ายสุด (ไม่รวมคำทั่วไป)
        String head = TAIL.matcher(rest).replaceFirst("");
        String best = null;
        int bestAt = Integer.MAX_VALUE;
        for (Compiled c : COMPILED) {
            if (AMBIGUOUS.contains(c.entry().word().toUpperCase(Locale.ROOT))) {
                continue;
            }
            Matcher m = c.pattern().matcher(head);
            // ENTRIES เรียงยาวก่อน -> ตำแหน่งเท่ากันได้คำยาวกว่า ("COOLER MASTER" ก่อน "COOLER")
            if (m.find() && m.start() < bestAt) {
                bestAt = m.start();
                best = c.entry().brand();
            }
        }
        return best;
    }
}
