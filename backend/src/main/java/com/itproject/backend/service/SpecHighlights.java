package com.itproject.backend.service;

import com.itproject.backend.util.TextCuts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ป้ายสเปกเด่น (ไม่เกิน 3 อัน) ของการ์ดหน้ารายการโปรด — ดึงจากชื่อ + สเปกสินค้าใน DB ตามหมวด
 * สเปกของแต่ละร้านเขียนไม่เหมือนกัน (JIB เป็นย่อหน้า, Advice คั่นด้วย /, Banana คั่นด้วย |) จึงจับด้วย regex แบบหลวม
 * หาไม่เจอ = ข้ามป้ายนั้น (ไม่แสดงป้ายว่าง)
 *
 * หมวด -> ป้าย (ตามลำดับ):
 *   Notebook           ความจุ SSD, ชนิด SSD, CPU
 *   Mouse              DPI, จำนวนปุ่ม, การเชื่อมต่อ
 *   Keyboard           รุ่น, จำนวนปุ่ม, การเชื่อมต่อ
 *   Headphone          รูปแบบหูฟัง, การเชื่อมต่อ, ขนาดไดรเวอร์
 *   Speaker            กำลังขับ (W), การเชื่อมต่อ, กันน้ำ (IPX)
 *   Monitor            ขนาดจอ, ความละเอียด, รีเฟรชเรต
 *   Printer            ชนิดเครื่องพิมพ์, ความละเอียด (dpi), Wi-Fi
 *   Accessories        พอร์ต, กำลังไฟ (W), การเชื่อมต่อ
 *   Mouse Pad          ขนาด, พื้นผิว
 *   Computer Hardware  รุ่นการ์ดจอ / CPU, ความจุ, ชนิดแรม, กำลังไฟ (PSU), ขนาดเคส — เอา 3 อันแรกที่เจอ
 *   Computer Set       CPU, แรม, ความจุ SSD
 */
public final class SpecHighlights {

    public static final int MAX = 3;
    /** ป้ายยาวเกินนี้ถือว่าจับผิด ไม่แสดง */
    private static final int MAX_LABEL = 22;

    private static final int I = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern STORAGE = Pattern.compile("\\b(\\d{3,4}\\s?GB|\\d(?:\\.\\d)?\\s?TB)\\b(?=[^/|•]{0,25}(SSD|NVMe|M\\.2|PCIe))", I);
    private static final Pattern STORAGE_ANY = Pattern.compile("\\b(\\d{3,4}\\s?GB|\\d(?:\\.\\d)?\\s?TB)\\s*(?:SSD|NVMe|M\\.2|PCIe)", I);
    private static final Pattern SSD_M2 = Pattern.compile("M\\.2", I);
    private static final Pattern SSD_NVME = Pattern.compile("NVMe|PCIe", I);
    private static final Pattern SSD_ANY = Pattern.compile("\\bSSD\\b", I);
    private static final Pattern CPU = Pattern.compile(
            "(Intel\\s+Core\\s+Ultra\\s+\\d|Intel\\s+Core\\s+i\\d|Intel\\s+Core\\s+\\d|Core\\s+Ultra\\s+\\d|Core\\s+i\\d"
                    + "|AMD\\s+Ryzen\\s+AI(?:\\s+\\d)?|AMD\\s+Ryzen\\s+\\d|Ryzen\\s+\\d|Apple\\s+M\\d(?:\\s+(?:Pro|Max))?"
                    + "|Intel\\s+(?:Celeron|Pentium|N\\d{3})|Snapdragon\\s+X\\s*\\w*|Intel\\s+i\\d"
                    // ชื่อคอมเซ็ตของ JIB: "I5-12400F", "RYZEN5 7500F"
                    + "|\\bI[3579](?=-\\d{4,5})|\\bRyzen\\d)", I);
    private static final Pattern RAM = Pattern.compile("\\b(\\d{1,2})\\s?GB\\b(?:\\s*\\(\\d+GB?x\\d\\))?(?=[^/|•]{0,12}(DDR\\d|LPDDR\\d|RAM))", I);
    /** "M.2 1TB" (ชื่อคอมเซ็ตของ JIB เขียนชนิดก่อนความจุ) */
    private static final Pattern STORAGE_AFTER = Pattern.compile("(?:M\\.2|SSD|NVMe)\\s+(\\d{3,4}\\s?GB|\\d(?:\\.\\d)?\\s?TB)\\b", I);
    private static final Pattern DDR = Pattern.compile("\\b(LP)?DDR(\\d)X?\\b", I);
    private static final Pattern DPI = Pattern.compile("([\\d,]{3,6})\\s?DPI", I);
    private static final Pattern BUTTONS = Pattern.compile("(\\d{1,2})\\s?(?:Buttons?|ปุ่ม)", I);
    private static final Pattern KEYS = Pattern.compile("(\\d{2,3})\\s?(?:Keys|ปุ่ม|คีย์)", I);
    private static final Pattern BLUETOOTH = Pattern.compile("(?:Bluetooth|บลูทูธ)\\s?(\\d\\.\\d)?", I);
    private static final Pattern WIRELESS_24 = Pattern.compile("2\\.4\\s?G(?:Hz)?", I);
    private static final Pattern WIRED = Pattern.compile("\\b(Wired|USB|มีสาย)\\b", I);
    private static final Pattern THAI_CHAR = Pattern.compile("[ก-๙]");
    private static final Pattern HEADPHONE_TYPE = Pattern.compile(
            "(True\\s+Wireless|Full\\s*(?:-\\s*)?Size|Over\\s*(?:-\\s*)?Ear|On\\s*(?:-\\s*)?Ear|In\\s*(?:-\\s*)?Ear|Earbuds|Open\\s*(?:-\\s*)?Ear|Neckband|Gaming\\s+Headset)", I);
    private static final Pattern DRIVER = Pattern.compile("(\\d{2})\\s?(?:mm|มม\\.?)\\s*(?:Driver|ไดรเวอร์)?|(?:Driver|ไดรเวอร์)[^\\d]{0,12}(\\d{2})\\s?(?:mm|มม)", I);
    private static final Pattern WATTS = Pattern.compile("\\b(\\d{1,4}(?:\\.\\d)?)\\s?W\\b(?!i)", I);
    private static final Pattern IPX = Pattern.compile("\\bIP(X?\\d{1,2})\\b", I);
    private static final Pattern SCREEN = Pattern.compile("\\b(\\d{2}(?:\\.\\d)?)\\s?(?:\"|inch|นิ้ว|\\u201D)", I);
    private static final Pattern RESOLUTION = Pattern.compile("\\b(\\d{3,4})\\s?[xX×]\\s?(\\d{3,4})\\b");
    private static final Pattern REFRESH = Pattern.compile("\\b(\\d{2,3})\\s?Hz\\b", I);
    private static final Pattern PRINTER_TYPE = Pattern.compile("(Ink\\s*Tank|Inkjet|Laser|Dot\\s*Matrix|แคร่ยาว|เลเซอร์|อิงค์แท็งค์|หมึกพ่น|Thermal)", I);
    private static final Pattern PRINT_DPI = Pattern.compile("(\\d{3,4}\\s?x\\s?\\d{3,4})\\s?dpi", I);
    private static final Pattern WIFI = Pattern.compile("Wi-?Fi", I);
    private static final Pattern PORT = Pattern.compile("(USB\\s?Type-?C|USB-C|USB\\s?Type-?A|USB-A|HDMI|DisplayPort|Lightning|Ethernet|VGA)", I);
    private static final Pattern PAD_SIZE = Pattern.compile("(\\d{2,4})\\s?[xX]\\s?(\\d{2,4})(?:\\s?[xX]\\s?[\\d.]+)?\\s?(mm|cm)", I);
    private static final Pattern PAD_SURFACE = Pattern.compile("\\b(Speed|Control|Balanced|Hybrid|Rubber|Cloth|Glass|Hard)\\b", I);
    private static final Pattern GPU_MODEL = Pattern.compile("\\b(RTX\\s?\\d{4}(?:\\s?Ti)?(?:\\s?SUPER)?|GTX\\s?\\d{3,4}(?:\\s?Ti)?|RX\\s?\\d{4}(?:\\s?XT)?|Arc\\s+[AB]\\d{3})\\b", I);
    private static final Pattern CAPACITY = Pattern.compile("\\b(\\d{1,4})\\s?(GB|TB)\\b(?:\\s*\\((\\d+GB?\\s?x\\s?\\d)\\))?", I);
    private static final Pattern CASE_TYPE = Pattern.compile("(Mid-Tower|Micro-Tower|Full-Tower|Mini-ITX|ATX)", I);

    /** คำที่ไม่ใช่ชื่อรุ่นของคีย์บอร์ด (ประเภทสินค้า/การเชื่อมต่อ/สี) */
    private static final Set<String> KEYBOARD_NOISE = Set.of("KEYBOARD", "WIRELESS", "BLUETOOTH", "GAMING", "MECHANICAL", "RGB",
            "COMBO", "SET", "MOUSE", "AND", "&", "+", "-", "คีย์บอร์ด", "ไร้สาย", "BLACK", "WHITE", "GRAPHITE", "GRAY", "GREY",
            "PINK", "BLUE", "RED", "SILVER", "PURPLE", "GREEN", "YELLOW", "ROSE", "OFF", "PALE", "LILAC", "TH", "EN", "THAI",
            "ENGLISH", "SWITCH", "USB", "WIRED", "OPTICAL", "TENKEYLESS");

    private static final Map<String, List<Function<Text, String>>> RULES = Map.ofEntries(
            Map.entry("Notebook", List.of(SpecHighlights::storage, SpecHighlights::ssdType, SpecHighlights::cpu)),
            Map.entry("Mouse", List.of(SpecHighlights::dpi, SpecHighlights::buttons, SpecHighlights::connection)),
            Map.entry("Keyboard", List.of(SpecHighlights::keyboardModel, SpecHighlights::keys, SpecHighlights::connection)),
            Map.entry("Headphone", List.of(SpecHighlights::headphoneType, SpecHighlights::connection, SpecHighlights::driver)),
            Map.entry("Speaker", List.of(SpecHighlights::watts, SpecHighlights::connection, SpecHighlights::ipx)),
            Map.entry("Monitor", List.of(SpecHighlights::screen, SpecHighlights::resolution, SpecHighlights::refresh)),
            Map.entry("Printer", List.of(SpecHighlights::printerType, SpecHighlights::printDpi, SpecHighlights::wifi)),
            Map.entry("Accessories", List.of(SpecHighlights::port, SpecHighlights::watts, SpecHighlights::connection)),
            Map.entry("Mouse Pad", List.of(SpecHighlights::padSize, SpecHighlights::padSurface)),
            Map.entry("Computer Hardware", List.of(SpecHighlights::gpuModel, SpecHighlights::cpu, SpecHighlights::capacity,
                    SpecHighlights::ddr, SpecHighlights::watts, SpecHighlights::caseType)),
            Map.entry("Computer Set", List.of(SpecHighlights::cpu, SpecHighlights::ram, SpecHighlights::storage)),
            Map.entry("Computer / PC", List.of(SpecHighlights::cpu, SpecHighlights::ram, SpecHighlights::storage)));

    /** ข้อความของสินค้า: name + spec (spec มาก่อน — ละเอียดกว่า) */
    record Text(String name, String spec, String brand) {
        String all() {
            return spec + " | " + name;
        }
    }

    private SpecHighlights() {
    }

    public static List<String> of(String category, String productName, String specification, String brand) {
        List<Function<Text, String>> rules = RULES.get(category);
        if (rules == null) {
            return List.of();
        }
        Text text = new Text(nz(productName), nz(specification), nz(brand));
        Set<String> out = new LinkedHashSet<>();
        for (Function<Text, String> rule : rules) {
            String value;
            try {
                value = rule.apply(text);
            } catch (RuntimeException e) {
                value = null;
            }
            if (value != null) {
                value = value.trim().replaceAll("\\s+", " ");
                if (!value.isEmpty() && value.length() <= MAX_LABEL) {
                    out.add(value);
                }
            }
            if (out.size() == MAX) {
                break;
            }
        }
        return new ArrayList<>(out);
    }

    // ===================== กฎแต่ละป้าย =====================

    static String storage(Text t) {
        String s = first(STORAGE, t.all(), 1);
        if (s == null) s = first(STORAGE_ANY, t.all(), 1);
        if (s == null) s = first(STORAGE_AFTER, t.all(), 1);
        return s == null ? null : s.replace(" ", "").toUpperCase(Locale.ROOT);
    }

    static String ssdType(Text t) {
        String s = t.all();
        if (SSD_M2.matcher(s).find()) return "M.2 SSD";
        if (SSD_NVME.matcher(s).find()) return "NVMe SSD";
        return SSD_ANY.matcher(s).find() ? "SSD" : null;
    }

    static String cpu(Text t) {
        String s = first(CPU, t.all(), 1);
        if (s == null) return null;
        s = s.replaceAll("\\s+", " ").replaceAll("(?i)^ryzen(\\d)", "Ryzen $1").replaceAll("(?i)^i([3579])$", "Core i$1");
        if (s.matches("(?i)(Core|Ryzen).*")) {
            s = (s.toLowerCase(Locale.ROOT).startsWith("core") ? "Intel " : "AMD ") + s;
        }
        s = s.replaceAll("(?i)^intel i", "Intel Core i");
        // ตัวพิมพ์ตามชื่อทางการ (ชื่อสินค้าบางร้านเป็นตัวใหญ่ทั้งหมด)
        return s.replaceAll("(?i)\\bintel\\b", "Intel").replaceAll("(?i)\\bcore\\b", "Core").replaceAll("(?i)\\bultra\\b", "Ultra")
                .replaceAll("(?i)\\bamd\\b", "AMD").replaceAll("(?i)\\bryzen\\b", "Ryzen").replaceAll("(?i)\\bCore i(\\d)", "Core i$1");
    }

    static String ram(Text t) {
        String s = first(RAM, t.all(), 1);
        return s == null ? null : s + "GB RAM";
    }

    static String dpi(Text t) {
        String s = first(DPI, t.all(), 1);
        return s == null ? null : s.replace(",", "") + " DPI";
    }

    static String buttons(Text t) {
        String s = first(BUTTONS, t.spec(), 1);
        return s == null ? null : s + " Buttons";
    }

    static String keys(Text t) {
        String s = first(KEYS, t.all(), 1);
        return s == null ? null : s + " Keys";
    }

    /** Bluetooth x.x > Wireless 2.4GHz > USB (มีสาย) */
    static String connection(Text t) {
        // สเปกละเอียดกว่าชื่อ (ชื่ออาจเขียนแค่ "(BLUETOOTH)" ทั้งที่ใช้ได้หลายแบบ) -> ดูสเปกก่อน ไม่เจอค่อยดูชื่อ
        String fromSpec = connectionIn(t.spec());
        return fromSpec != null ? fromSpec : connectionIn(t.name());
    }

    private static String connectionIn(String s) {
        Matcher bt = BLUETOOTH.matcher(s);
        if (bt.find()) return bt.group(1) == null ? "Bluetooth" : "Bluetooth " + bt.group(1);
        if (WIRELESS_24.matcher(s).find()) return "Wireless 2.4GHz";
        Matcher wired = WIRED.matcher(s);
        return wired.find() ? (wired.group(1).equalsIgnoreCase("USB") ? "USB" : "มีสาย") : null;
    }

    /** ชื่อรุ่นจากชื่อสินค้า: ตัดประเภทสินค้า/แบรนด์/สี/วงเล็บออก เหลือคำแรก ๆ เช่น "MX KEYS S" */
    static String keyboardModel(Text t) {
        // ส่วนหลัง " - " เป็นสี/สวิตช์/layout ไม่ใช่ชื่อรุ่น
        String name = TextCuts.beforeSpacedDash(t.name()).replaceAll("\\([^)\\r\\n]*\\)", " ").replaceAll("[\\[\\]]", " ");
        List<String> all = new ArrayList<>();
        for (String w : name.split("\\s+")) {
            String upper = w.toUpperCase(Locale.ROOT);
            if (w.isBlank() || KEYBOARD_NOISE.contains(upper) || upper.equalsIgnoreCase(t.brand())) continue;
            if (THAI_CHAR.matcher(upper).find()) continue;
            all.add(w);
        }
        // ร้านไม่ระบุแบรนด์ (JIB) -> คำแรกที่เหลือคือแบรนด์ ("KEYBOARD (คีย์บอร์ด) FANTECH MK894 ...")
        boolean unknownBrand = t.brand().isBlank() || t.brand().equalsIgnoreCase("Unknown");
        if (unknownBrand && all.size() > 1) all.remove(0);
        List<String> words = all.subList(0, Math.min(3, all.size()));
        if (words.isEmpty()) return null;
        String model = String.join(" ", words);
        return model.length() <= 14 ? model : words.get(0);
    }

    static String headphoneType(Text t) {
        String s = first(HEADPHONE_TYPE, t.all(), 1);
        if (s == null) return null;
        String n = s.toLowerCase(Locale.ROOT).replaceAll("[\\s-]+", " ");
        return switch (n) {
            case "true wireless" -> "True Wireless";
            case "full size", "fullsize", "over ear" -> "Over-Ear";
            case "on ear" -> "On-Ear";
            case "in ear" -> "In-Ear";
            case "earbuds" -> "Earbuds";
            case "open ear" -> "Open-Ear";
            case "neckband" -> "Neckband";
            default -> "Gaming Headset";
        };
    }

    static String driver(Text t) {
        Matcher m = DRIVER.matcher(t.all());
        while (m.find()) {
            String mm = m.group(1) != null ? m.group(1) : m.group(2);
            int v = Integer.parseInt(mm);
            if (v >= 6 && v <= 60) return mm + "mm Driver";
        }
        return null;
    }

    static String watts(Text t) {
        String s = first(WATTS, t.all(), 1);
        return s == null ? null : s + "W";
    }

    static String ipx(Text t) {
        String s = first(IPX, t.all(), 1);
        return s == null ? null : "IP" + s.toUpperCase(Locale.ROOT);
    }

    static String screen(Text t) {
        String s = first(SCREEN, t.all(), 1);
        return s == null ? null : s + " นิ้ว";
    }

    static String resolution(Text t) {
        Matcher m = RESOLUTION.matcher(t.all());
        return m.find() ? m.group(1) + "x" + m.group(2) : null;
    }

    static String refresh(Text t) {
        Matcher m = REFRESH.matcher(t.all());
        while (m.find()) {
            int hz = Integer.parseInt(m.group(1));
            if (hz >= 50 && hz <= 600) return hz + "Hz";
        }
        return null;
    }

    static String printerType(Text t) {
        String s = first(PRINTER_TYPE, t.all(), 1);
        if (s == null) return null;
        String n = s.toLowerCase(Locale.ROOT).replace(" ", "");
        return switch (n) {
            case "inktank", "อิงค์แท็งค์" -> "Ink Tank";
            case "inkjet", "หมึกพ่น" -> "Inkjet";
            case "laser", "เลเซอร์" -> "Laser";
            case "dotmatrix", "แคร่ยาว" -> "Dot Matrix";
            default -> "Thermal";
        };
    }

    static String printDpi(Text t) {
        String s = first(PRINT_DPI, t.all(), 1);
        return s == null ? null : s.replace(" ", "") + " dpi";
    }

    static String wifi(Text t) {
        return WIFI.matcher(t.all()).find() ? "Wi-Fi" : null;
    }

    static String port(Text t) {
        String s = first(PORT, t.all(), 1);
        if (s == null) return null;
        String n = s.toUpperCase(Locale.ROOT).replaceAll("\\s", "");
        if (n.contains("TYPE-C") || n.contains("TYPEC") || n.equals("USB-C")) return "USB-C";
        if (n.contains("TYPE-A") || n.contains("TYPEA") || n.equals("USB-A")) return "USB-A";
        return n.equals("DISPLAYPORT") ? "DisplayPort" : n.equals("ETHERNET") ? "Ethernet" : n.equals("LIGHTNING") ? "Lightning" : n;
    }

    static String padSize(Text t) {
        Matcher m = PAD_SIZE.matcher(t.all());
        return m.find() ? m.group(1) + "x" + m.group(2) + " " + m.group(3).toLowerCase(Locale.ROOT) : null;
    }

    static String padSurface(Text t) {
        String s = first(PAD_SURFACE, t.all(), 1);
        return s == null ? null : Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase(Locale.ROOT);
    }

    static String gpuModel(Text t) {
        String s = first(GPU_MODEL, t.all(), 1);
        return s == null ? null : s.toUpperCase(Locale.ROOT).replaceAll("(RTX|GTX|RX)\\s?", "$1 ").replace("ARC ", "Arc ");
    }

    static String capacity(Text t) {
        Matcher m = CAPACITY.matcher(t.all());
        if (!m.find()) return null;
        return m.group(1) + m.group(2).toUpperCase(Locale.ROOT);
    }

    static String ddr(Text t) {
        Matcher m = DDR.matcher(t.all());
        return m.find() ? (m.group(1) == null ? "" : "LP") + "DDR" + m.group(2) : null;
    }

    static String caseType(Text t) {
        return first(CASE_TYPE, t.all(), 1);
    }

    // ===================== ช่วย =====================

    private static String first(Pattern p, String s, int group) {
        Matcher m = p.matcher(s);
        return m.find() ? m.group(group) : null;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
