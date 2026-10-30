package com.itproject.backend.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * อ่านเงื่อนไขสเปคจากข้อความ ("โน้ตบุ๊ค RAM เกิน 16", "จอ 27 นิ้ว 144Hz ขึ้นไป", "การ์ดจอ rtx 4060", "เมาส์ dpi อย่างน้อย 16000")
 * เป็นรายการ Constraint ที่ SpecFilter ใช้กรองสินค้าจริงด้วยค่าที่ SpecFields อ่านได้จากสเปคสินค้า
 *  - key ของ Constraint = ชื่อหัวข้อสเปค (ตรงกับ SpecFields หรือเป็นหัวข้อสังเคราะห์ เช่น screenInch ที่ SpecFilter แปลงต่อ)
 *  - ตัวเลข: เกิน/มากกว่า = GT, อย่างน้อย/ขึ้นไป = GE, ไม่เกิน = LE, ต่ำกว่า/น้อยกว่า = LT
 *    ไม่มีคำเปรียบเทียบ: สเปคที่ยิ่งมากยิ่งดี = GE, ยิ่งน้อยยิ่งดี = LE, อื่น ๆ (ขนาดจอ จำนวนปุ่ม) = EQ (ขนาดจอ ±0.5 นิ้ว)
 *  - ข้อความ: ค่าสเปคต้องมีคำนั้น (เช่น CPU มี "i7", การ์ดจอมี "rtx 4060")
 * วลีที่จับได้ถูกตัดออกจากข้อความ (remainingText) ก่อนอ่านงบ — "RAM ไม่เกิน 16" จะไม่กลายเป็นงบไม่เกิน 16 บาท
 */
public final class SpecQuery {

    public enum Op { GT, GE, LT, LE, EQ, HAS }

    /**
     * เงื่อนไขหนึ่งข้อ
     * @param key          หัวข้อสเปค (ดู SpecFilter.FIELD_KEYS)
     * @param label        ชื่อที่แสดงให้ผู้ใช้เห็น
     * @param op           ตัวเปรียบเทียบ (HAS = ค่าข้อความต้องตรง valuePattern)
     * @param number       ค่าตัวเลขในหน่วยฐานของหัวข้อ (GB, กรัม, นิ้ว, Hz, ms, ...) หรือ null สำหรับ HAS
     * @param tolerance    ช่วงยอมรับของ EQ
     * @param valuePattern regex (ตัวพิมพ์เล็ก) ที่ค่าข้อความต้องมี สำหรับ HAS
     * @param display      ข้อความแสดงเงื่อนไข เช่น "RAM มากกว่า 16 GB"
     */
    public record Constraint(String key, String label, Op op, Double number, double tolerance, String valuePattern, String display) {
    }

    /** ผลการอ่าน: เงื่อนไข + วลีที่ใช้ไป (ไว้ตัดออกตอนหาคำที่ไม่รู้จัก) + ข้อความที่เหลือหลังตัดวลีสเปค */
    public record Extracted(List<Constraint> constraints, List<String> matchedPhrases, String remainingText) {
        public static final Extracted NONE = new Extracted(List.of(), List.of(), "");
    }

    private static final int I = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String NUM = "(\\d+(?:\\.\\d+)?)";
    private static final String CMP_BEFORE = "(เกิน|มากกว่า|สูงกว่า|อย่างน้อย|ไม่ต่ำกว่า|ขั้นต่ำ|ตั้งแต่|ไม่เกิน|สูงสุด|ต่ำกว่า|น้อยกว่า|ประมาณ|ราว"
            + "|more than|greater than|over|above|at least|min(?:imum)?|at most|max(?:imum)?|less than|under|below|about|>=|<=|>|<|=)?";
    private static final String CMP_AFTER = "(ขึ้นไป|up|\\+|or more|ลงมา|or less)?";

    private enum Default { GE, LE, EQ }

    /** หัวข้อสเปคที่เป็นตัวเลข */
    private record NumSpec(String key, String label, String trigger, String unit, Map<String, Double> unitFactors,
                           String unitName, Default dflt, double tolerance, boolean unitRequired, Set<String> categories) {
    }

    /** ตัวเลือกของหัวข้อสเปคแบบข้อความ: messageRegex = รูปในข้อความผู้ใช้, valueRegex = ที่ค่าสเปคต้องมี ($1.. แทนด้วยกลุ่มที่จับได้) */
    private record TextOption(String messageRegex, String valueRegex, String display) {
    }

    private record TextSpec(String key, String label, List<TextOption> options, Set<String> categories) {
    }

    private static final Set<String> ANY = Set.of();
    private static final Set<String> COMPUTERS = Set.of("Notebook", "Computer Set,Computer / PC");
    private static final Map<String, Double> GB = Map.of("gb", 1.0, "gig", 1.0, "กิก", 1.0, "กิ๊ก", 1.0, "จิ๊ก", 1.0, "จิก", 1.0);

    private static final List<NumSpec> NUM_SPECS = List.of(
            new NumSpec("ram", "RAM", "ram|แรม|หน่วยความจำ|memory", "gb|gig|กิ๊ก|กิก|จิ๊ก|จิก", GB, "GB", Default.GE, 0, false, ANY),
            new NumSpec("ssd", "ความจุ SSD", "ssd|hdd|ความจุ|พื้นที่เก็บข้อมูล|พื้นที่|storage|ฮาร์ดดิสก์|harddisk|rom",
                    "tb|เทระ|เทรา|gb|gig|กิ๊ก|กิก", Map.of("tb", 1000.0, "เทระ", 1000.0, "เทรา", 1000.0, "gb", 1.0, "gig", 1.0, "กิ๊ก", 1.0, "กิก", 1.0),
                    "GB", Default.GE, 0, false, ANY),
            new NumSpec("vram", "หน่วยความจำการ์ดจอ", "vram|การ์ดจอ|gpu", "gb|gig", GB, "GB", Default.GE, 0, true, ANY),
            new NumSpec("weight", "น้ำหนัก", "น้ำหนัก|หนัก|weight", "kg|กก\\.?|กิโลกรัม|กิโล|grams?|g|กรัม",
                    Map.of("kg", 1000.0, "กก", 1000.0, "กก.", 1000.0, "กิโลกรัม", 1000.0, "กิโล", 1000.0, "g", 1.0, "gram", 1.0, "grams", 1.0, "กรัม", 1.0),
                    "กรัม", Default.LE, 0, true, ANY),
            new NumSpec("screenInch", "ขนาดจอ", "ขนาดหน้าจอ|ขนาดจอ|จอขนาด|หน้าจอ|จอ|screen|display|ขนาด", "นิ้ว|inches|inch|\"|”",
                    Map.of("นิ้ว", 1.0, "inch", 1.0, "inches", 1.0, "\"", 1.0, "”", 1.0), "นิ้ว", Default.EQ, 0.5, true, ANY),
            new NumSpec("refresh", "รีเฟรชเรต", "รีเฟรชเรท|รีเฟรชเรต|รีเฟรช|refresh rate|refresh", "hz|เฮิรตซ์|เฮิร์ตซ์",
                    Map.of("hz", 1.0, "เฮิรตซ์", 1.0, "เฮิร์ตซ์", 1.0), "Hz", Default.GE, 0, true, ANY),
            new NumSpec("response", "Response Time", "response time|response|ตอบสนอง", "ms|มิลลิวินาที",
                    Map.of("ms", 1.0, "มิลลิวินาที", 1.0), "ms", Default.LE, 0, true, ANY),
            new NumSpec("dpi", "DPI", "dpi|cpi", "dpi|cpi", Map.of("dpi", 1.0, "cpi", 1.0), "DPI", Default.GE, 0, false, ANY),
            new NumSpec("buttons", "จำนวนปุ่ม", "จำนวนปุ่ม", "ปุ่ม|buttons?", Map.of("ปุ่ม", 1.0, "button", 1.0, "buttons", 1.0),
                    "ปุ่ม", Default.EQ, 0, true, Set.of("Mouse")),
            new NumSpec("battery", "แบตเตอรี่", "แบตเตอรี่|แบตเตอรี|แบต|battery|ใช้งานได้|เล่นได้", "ชั่วโมง|ชม\\.?|hours?|hrs?|h",
                    Map.of("ชั่วโมง", 1.0, "ชม", 1.0, "ชม.", 1.0, "hour", 1.0, "hours", 1.0, "hr", 1.0, "hrs", 1.0, "h", 1.0),
                    "ชั่วโมง", Default.GE, 0, true, ANY),
            new NumSpec("watt", "กำลังขับ/กำลังไฟ", "กำลังขับ|กำลังไฟ|กำลังวัตต์|power|output", "วัตต์|watts?|w",
                    Map.of("วัตต์", 1.0, "watt", 1.0, "watts", 1.0, "w", 1.0), "W", Default.GE, 0, true, ANY),
            new NumSpec("speed", "ความเร็วพิมพ์", "ความเร็วพิมพ์|ความเร็ว|speed", "ppm|ipm|แผ่น\\s?/\\s?นาที|แผ่นต่อนาที|หน้าต่อนาที|หน้า\\s?/\\s?นาที",
                    Map.of("ppm", 1.0, "ipm", 1.0), "แผ่น/นาที", Default.GE, 0, true, Set.of("Printer")),
            new NumSpec("thickness", "ความหนา", "ความหนา|หนา|thickness|thick", "mm|มม\\.?|มิลลิเมตร|มิล",
                    Map.of("mm", 1.0, "มม", 1.0, "มม.", 1.0, "มิลลิเมตร", 1.0, "มิล", 1.0), "mm", Default.EQ, 0.5, true, Set.of("Mouse Pad")),
            new NumSpec("driver", "ไดรเวอร์", "ไดรเวอร์|ไดร์เวอร์|driver", "mm|มม\\.?|มิล",
                    Map.of("mm", 1.0, "มม", 1.0, "มม.", 1.0, "มิล", 1.0), "mm", Default.GE, 0, true, Set.of("Headphone")),
            new NumSpec("read", "ความเร็วอ่าน", "ความเร็วอ่าน|อ่าน|read", "mb/s|mbps|mb", Map.of("mb/s", 1.0, "mbps", 1.0, "mb", 1.0),
                    "MB/s", Default.GE, 0, true, ANY),
            new NumSpec("warranty", "การรับประกัน", "รับประกัน|ประกัน|warranty", "ปี|years?|yrs?", Map.of("ปี", 1.0, "year", 1.0, "years", 1.0,
                    "yr", 1.0, "yrs", 1.0), "ปี", Default.GE, 0, true, ANY),
            new NumSpec("polling", "Polling Rate", "polling rate|polling", "hz", Map.of("hz", 1.0), "Hz", Default.GE, 0, true, Set.of("Mouse")),
            // ชิ้นส่วนคอมพิวเตอร์ (หมวด Computer Hardware)
            new NumSpec("boost", "Boost Clock", "boost clock|boost|บูสต์", "mhz|ghz", Map.of("mhz", 1.0, "ghz", 1000.0), "MHz", Default.GE, 0, true, ANY),
            new NumSpec("cores", "จำนวนคอร์", "จำนวนคอร์", "คอร์|cores?", Map.of("คอร์", 1.0, "core", 1.0, "cores", 1.0), "คอร์", Default.GE, 0, true, ANY),
            new NumSpec("clock", "ความเร็ว CPU", "ความเร็วซีพียู|ความเร็ว cpu|clock|ความเร็ว", "ghz", Map.of("ghz", 1.0), "GHz", Default.GE, 0, true, ANY),
            new NumSpec("cache", "แคช", "แคช|cache", "mb", Map.of("mb", 1.0), "MB", Default.GE, 0, true, ANY),
            new NumSpec("bus", "บัสแรม", "บัส|bus", "mhz|mt/s", Map.of("mhz", 1.0, "mt/s", 1.0), "MHz", Default.GE, 0, false, ANY),
            new NumSpec("m2", "สล็อต M.2", "m\\.2|m2", "สล็อต|slots?", Map.of("สล็อต", 1.0, "slot", 1.0, "slots", 1.0), "สล็อต", Default.GE, 0, true, ANY),
            new NumSpec("latency", "CL (Latency)", "cl", "", Map.of(), "", Default.LE, 0, false, ANY),
            new NumSpec("ipx", "กันน้ำ (IPX)", "ipx|ip", "", Map.of(), "", Default.GE, 0, false, ANY));

    private static final List<TextSpec> TEXT_SPECS = List.of(
            new TextSpec("cpu", "CPU", List.of(
                    new TextOption("(?:core\\s?)?ultra\\s?([579])\\b", "ultra\\s?$1(?!\\d)", "Core Ultra $1"),
                    new TextOption("(?<![a-z0-9])(?:core\\s?)?i([3579])(?![0-9a-z])", "(?<![a-z0-9])i$1(?!\\d)", "Core i$1"),
                    new TextOption("(?<![a-z])core\\s([3579])(?!\\d)", "core\\s?$1(?!\\d)", "Core $1"),
                    new TextOption("ryzen\\s?ai", "ryzen\\s?ai", "Ryzen AI"),
                    new TextOption("ryzen\\s?([3579])(?!\\d)", "ryzen\\s?(?:ai\\s?)?$1(?!\\d)", "Ryzen $1"),
                    new TextOption("\\b(celeron|pentium|athlon|snapdragon|mediatek)\\b", "$1", "$1"),
                    new TextOption("(?:apple\\s?|ชิป\\s?)m([1-4])\\b", "(?<![a-z0-9.])m$1(?![0-9.])", "Apple M$1"),
                    new TextOption("(?:ซีพียู|cpu)\\s?(intel|amd)\\b", "$1", "$1")), COMPUTERS),
            new TextSpec("gpu", "การ์ดจอ", List.of(
                    new TextOption("\\b(rtx|gtx|rx|arc)\\s?(\\d{3,4})\\s?(ti|super|xtx|xt)\\b", "$1\\s?$2\\s?$3", "$1 $2 $3"),
                    new TextOption("\\b(rtx|gtx|rx|arc)\\s?(\\d{3,4})(?!\\d)", "$1\\s?$2(?!\\d)", "$1 $2"),
                    new TextOption("การ์ดจอแยก|dedicated (?:gpu|graphics)|discrete", "^(?!.*(?:ออนบอร์ด|integrated|on ?board)).*(?:rtx|gtx|rx|radeon|arc|geforce)", "การ์ดจอแยก"),
                    new TextOption("การ์ดจอออนบอร์ด|ออนบอร์ด|on ?board|integrated graphics", "ออนบอร์ด|integrated|on ?board|iris|uhd graphics|radeon graphics", "การ์ดจอออนบอร์ด"),
                    new TextOption("\\b(rtx|gtx|geforce|radeon)\\b", "$1", "$1")), ANY),
            new TextSpec("resolution", "ความละเอียด", List.of(
                    new TextOption("\\b(?:4k|uhd|2160p)\\b", "3840|4k|uhd|2160", "4K"),
                    new TextOption("\\b(?:2k|qhd|wqhd|1440p)\\b", "2560|1440|qhd|2k", "2K (QHD)"),
                    new TextOption("\\b(?:fhd|full\\s?hd|1080p)\\b", "1920|1080|fhd|full\\s?hd", "Full HD"),
                    new TextOption("\\bwuxga\\b", "1920\\s?x\\s?1200|wuxga", "WUXGA"),
                    new TextOption("\\b(?:2\\.8k|3k)\\b", "2880|2\\.8k|3k", "2.8K"),
                    new TextOption("\\b5k\\b", "5120|5k", "5K")), ANY),
            new TextSpec("panel", "ชนิดพาเนล", List.of(
                    new TextOption("\\b(?:qd-?oled|oled)\\b", "oled", "OLED"),
                    new TextOption("mini[\\s-]?led", "mini[\\s-]?led", "Mini LED"),
                    new TextOption("\\bips\\b", "\\bips\\b", "IPS"),
                    new TextOption("(?:จอ|panel|พาเนล)\\s?va\\b", "\\bva\\b", "VA"),
                    new TextOption("(?:จอ|panel|พาเนล)\\s?tn\\b", "\\btn\\b", "TN")), ANY),
            new TextSpec("os", "ระบบปฏิบัติการ", List.of(
                    new TextOption("\\bwindows(?:\\s?1[01])?\\b|\\bwin\\s?1[01]\\b", "win", "Windows"),
                    new TextOption("\\bmac\\s?os\\b", "mac", "macOS"),
                    new TextOption("chrome\\s?os|chromebook", "chrome", "ChromeOS"),
                    new TextOption("free\\s?dos|\\bno\\s?os\\b|ไม่มี\\s?os|ไม่มีวินโดว์", "dos|no os|ไม่มี|without", "ไม่มี OS")), COMPUTERS),
            new TextSpec("layout", "ขนาดคีย์บอร์ด", List.of(
                    new TextOption("\\btkl\\b|tenkeyless", "tkl|tenkeyless|87", "TKL"),
                    new TextOption("full\\s?size|ฟูลไซส์|ฟูลไซซ์", "full\\s?size|100\\s?%|104|108", "Full Size"),
                    new TextOption("\\b(\\d{2,3})\\s?%", "$1\\s?%", "$1%")), Set.of("Keyboard")),
            new TextSpec("switch", "สวิตช์", List.of(
                    new TextOption("(?:สวิตช์|สวิทช์|switch)\\s?(?:สี)?แดง|\\bred\\s?switch", "red|linear", "Red"),
                    new TextOption("(?:สวิตช์|สวิทช์|switch)\\s?(?:สี)?(?:ฟ้า|น้ำเงิน)|\\bblue\\s?switch", "blue|clicky", "Blue"),
                    new TextOption("(?:สวิตช์|สวิทช์|switch)\\s?(?:สี)?น้ำตาล|\\bbrown\\s?switch", "brown|tactile", "Brown"),
                    new TextOption("(?:สวิตช์|สวิทช์|switch)\\s?(?:สี)?เหลือง|\\byellow\\s?switch", "yellow", "Yellow"),
                    new TextOption("(?:สวิตช์|สวิทช์|switch)\\s?(?:สี)?เงิน|\\bsilver\\s?switch", "silver", "Silver"),
                    new TextOption("\\b(linear|tactile|clicky)\\b", "$1", "$1")), Set.of("Keyboard")),
            new TextSpec("connection", "การเชื่อมต่อ", List.of(
                    new TextOption("มีสาย|แบบสาย|ใช้สาย|\\bwired\\b", "มีสาย|สาย 3\\.5|wired", "มีสาย"),
                    new TextOption("3\\.5\\s?mm|\\baux\\b|แจ็ค", "3\\.5", "สาย 3.5mm")), ANY),
            new TextSpec("type", "รูปแบบหูฟัง", List.of(
                    new TextOption("true\\s?wireless|\\btws\\b", "true\\s?wireless", "True Wireless"),
                    new TextOption("in[\\s-]?ear|อินเอียร์", "in[\\s-]?ear|true\\s?wireless", "In-Ear"),
                    new TextOption("over[\\s-]?ear|ครอบหู|full\\s?size", "over[\\s-]?ear", "Over-Ear"),
                    new TextOption("on[\\s-]?ear|แนบหู", "on[\\s-]?ear", "On-Ear")), Set.of("Headphone")),
            new TextSpec("ipxAny", "กันน้ำ", List.of(
                    new TextOption("กันน้ำ|waterproof|water\\s?resistant", "ip", "กันน้ำ")), ANY),
            new TextSpec("printerType", "ชนิดเครื่องพิมพ์", List.of(
                    new TextOption("ink\\s?tank|แท็งค์|แทงค์|แท้งค์|\\btank\\b", "ink\\s?tank|แท็งค์", "Ink Tank"),
                    new TextOption("inkjet|อิงค์เจ็ท|อิงค์เจ็ต|หมึกพ่น", "inkjet|หมึกพ่น", "Inkjet"),
                    new TextOption("laser|เลเซอร์", "laser|เลเซอร์", "Laser")), Set.of("Printer")),
            new TextSpec("functions", "ฟังก์ชัน", List.of(
                    new TextOption("สแกน|\\bscan", "สแกน", "สแกน"),
                    new TextOption("ถ่ายเอกสาร|\\bcopy", "ถ่ายเอกสาร", "ถ่ายเอกสาร"),
                    new TextOption("แฟกซ์|\\bfax", "แฟกซ์", "แฟกซ์"),
                    new TextOption("all[\\s-]?in[\\s-]?one|ออลอินวัน|มัลติฟังก์ชัน", "สแกน", "All-in-One")), Set.of("Printer")),
            new TextSpec("wifi", "Wi-Fi", List.of(
                    new TextOption("wi-?fi|ไวไฟ|wireless", "มี", "Wi-Fi")), Set.of("Printer")),
            new TextSpec("surface", "พื้นผิว", List.of(
                    new TextOption("ผิวผ้า|แบบผ้า|\\bcloth\\b", "cloth|ผ้า", "ผ้า"),
                    new TextOption("ผิวแข็ง|แบบแข็ง|\\bhard\\b", "hard|แข็ง", "แข็ง"),
                    new TextOption("กระจก|\\bglass\\b", "glass|กระจก", "กระจก"),
                    new TextOption("\\b(speed|control)\\b", "$1", "$1")), Set.of("Mouse Pad")),
            new TextSpec("port", "พอร์ต", List.of(
                    new TextOption("usb[\\s-]?c|type[\\s-]?c", "usb-c", "USB-C"),
                    new TextOption("usb[\\s-]?a|type[\\s-]?a", "usb-a", "USB-A"),
                    new TextOption("\\b(lightning|hdmi|displayport|ethernet|thunderbolt)\\b", "$1", "$1")), Set.of("Accessories", "Computer Hardware")),
            new TextSpec("chipset", "ชิปเซ็ตเมนบอร์ด", List.of(
                    new TextOption("\\b([abhxzq]\\d{3}[a-z]?)\\b", "$1", "$1")), Set.of("Computer Set,Computer / PC", "Computer Hardware")),
            new TextSpec("socket", "ซ็อกเก็ต", List.of(
                    new TextOption("\\blga\\s?(\\d{4})\\b", "$1", "LGA $1"),
                    new TextOption("\\b(am[45])\\b", "$1", "$1")), Set.of("Computer Hardware")),
            new TextSpec("ramType", "ชนิดแรม", List.of(
                    new TextOption("\\b(lp)?ddr\\s?([345])(x)?\\b", "$1ddr$2", "$1DDR$2")), ANY),
            new TextSpec("vramType", "ชนิดหน่วยความจำการ์ดจอ", List.of(
                    new TextOption("\\bgddr\\s?([5-7])(x)?\\b", "gddr$1", "GDDR$1")), ANY),
            new TextSpec("driveType", "ชนิดไดรฟ์", List.of(
                    new TextOption("\\bnvme\\b", "nvme", "NVMe"),
                    new TextOption("\\bsata\\b", "sata", "SATA"),
                    new TextOption("\\bpcie\\s?([345])(?:\\.0)?\\b", "pcie\\s?$1", "PCIe $1")), Set.of("Computer Hardware")),
            new TextSpec("efficiency", "มาตรฐาน 80 Plus", List.of(
                    new TextOption("80\\s?\\+?\\s?plus\\s?(bronze|silver|gold|platinum|titanium|white)|\\b(bronze|gold|platinum|titanium)\\b",
                            "$1$2", "80 Plus $1$2")), Set.of("Computer Hardware")),
            new TextSpec("modular", "สายแบบถอดได้", List.of(
                    new TextOption("full\\s?modular", "full", "Full Modular"),
                    new TextOption("semi\\s?modular", "semi", "Semi Modular")), Set.of("Computer Hardware")),
            new TextSpec("form", "ขนาดบอร์ด", List.of(
                    new TextOption("\\b(?:micro[\\s-]?atx|m-?atx)\\b", "micro", "Micro-ATX"),
                    new TextOption("\\bmini[\\s-]?itx\\b", "mini-itx|itx", "Mini-ITX"),
                    new TextOption("\\b(?:e-?atx|atx)\\b", "atx", "ATX"),
                    new TextOption("\\bsfx\\b", "sfx", "SFX")), Set.of("Computer Hardware")),
            new TextSpec("lighting", "ไฟคีย์บอร์ด", List.of(
                    new TextOption("backlit|backlight|ไฟขาว|white\\s?led|ไฟแบ็คไลท์", "backlit|backlight|white", "Backlight")), Set.of("Keyboard")),
            new TextSpec("sensor", "เซ็นเซอร์", List.of(
                    new TextOption("(?:เซ็นเซอร์|เซนเซอร์|sensor)\\s?([a-z][a-z0-9-]{2,})", "$1", "$1")), Set.of("Mouse")));

    private SpecQuery() {
    }

    /**
     * @param lowerMessage ข้อความ (ตัวพิมพ์เล็กแล้ว) — ยังมีวรรณยุกต์ครบ
     * @param categoryKey  หมวดที่อ่านได้ (null = ไม่รู้หมวด) ใช้เลือกความหมายของหน่วยที่ซ้ำกัน เช่น Hz ของเมาส์ = Polling Rate
     */
    public static Extracted extract(String lowerMessage, String categoryKey) {
        if (lowerMessage == null || lowerMessage.isBlank()) {
            return new Extracted(List.of(), List.of(), lowerMessage == null ? "" : lowerMessage);
        }
        StringBuilder text = new StringBuilder(lowerMessage.toLowerCase(Locale.ROOT));
        List<Constraint> out = new ArrayList<>();
        List<String> phrases = new ArrayList<>();
        for (NumSpec spec : NUM_SPECS) {
            if (!appliesTo(spec.categories(), categoryKey) || !numSpecMeaningful(spec, categoryKey)) {
                continue;
            }
            extractNumeric(spec, text, out, phrases, categoryKey);
        }
        extractBareCapacity(text, out, phrases, categoryKey);
        for (TextSpec spec : TEXT_SPECS) {
            if (!appliesTo(spec.categories(), categoryKey)) {
                continue;
            }
            for (TextOption option : spec.options()) {
                Pattern p = Pattern.compile(option.messageRegex(), I);
                Matcher m = p.matcher(text);
                int from = 0;
                while (m.find(from)) {
                    if (spec.key().equals("resolution") && looksLikeMoney(text, m.start(), m.end())) {
                        from = m.end();
                        continue;
                    }
                    String value = substitute(option.valueRegex(), m);
                    String shown = substitute(option.display(), m).replaceAll("\\s+", " ").trim();
                    if (option.display().startsWith("$")) {
                        shown = shown.toUpperCase(Locale.ROOT); // ค่าที่มาจากข้อความผู้ใช้ เช่น "rtx 4060" -> "RTX 4060"
                    }
                    out.add(new Constraint(spec.key(), spec.label(), Op.HAS, null, 0, value, spec.label() + " " + shown));
                    phrases.add(m.group());
                    blank(text, m.start(), m.end());
                    m = p.matcher(text);
                    from = 0;
                }
            }
        }
        return new Extracted(dedupe(out), phrases, text.toString());
    }

    private static boolean appliesTo(Set<String> categories, String categoryKey) {
        return categories.isEmpty() || (categoryKey != null && categories.contains(categoryKey));
    }

    /** หน่วยซ้ำกันระหว่างหมวด: Hz ของเมาส์ = Polling (ไม่ใช่รีเฟรชเรต), ขนาด/นิ้ว ไม่ใช้กับเมาส์/คีย์บอร์ด */
    private static boolean numSpecMeaningful(NumSpec spec, String categoryKey) {
        if (spec.key().equals("refresh") && "Mouse".equals(categoryKey)) {
            return false;
        }
        return !spec.key().equals("screenInch") || categoryKey == null
                || Set.of("Notebook", "Monitor", "Computer Set,Computer / PC").contains(categoryKey);
    }

    private static void extractNumeric(NumSpec spec, StringBuilder text, List<Constraint> out, List<String> phrases, String categoryKey) {
        if (spec.key().equals("latency")) {
            // "cl16", "cl 30" — ค่ายิ่งน้อยยิ่งเร็ว ไม่มีคำเปรียบเทียบ = ไม่เกินค่านั้น
            Pattern p = Pattern.compile("(?<![a-z])" + CMP_BEFORE + "\\s*cl\\s?(\\d{2})(?!\\d)\\s*" + CMP_AFTER, I);
            Matcher m = p.matcher(text);
            while (m.find()) {
                double v = Double.parseDouble(m.group(2));
                Op op = opOf(m.group(1), m.group(3), spec.dflt());
                add(out, phrases, text, m, spec, op, v, describe(spec, op, v));
                m = p.matcher(text);
            }
            return;
        }
        if (spec.key().equals("ipx")) {
            // "ipx7", "ip67" (ตัวหลังคือระดับกันน้ำ) — อย่างน้อยระดับนั้น
            Pattern p = Pattern.compile("\\bip[0-6x]?\\s?([4-8])(?!\\d)\\s*(?:ขึ้นไป)?", I);
            Matcher m = p.matcher(text);
            while (m.find()) {
                double v = Double.parseDouble(m.group(1));
                add(out, phrases, text, m, spec, Op.GE, v, "กันน้ำ IPX" + m.group(1) + " ขึ้นไป");
                m = p.matcher(text);
            }
            return;
        }
        String unit = "(" + spec.unit() + ")";
        // แบบ 1: คำเรียกหัวข้อ [คำเปรียบเทียบ] ตัวเลข [หน่วย] [ขึ้นไป] — "ram เกิน 16", "จอ 27 นิ้ว", "แบต 30 ชั่วโมงขึ้นไป"
        Pattern withTrigger = Pattern.compile("(?:" + spec.trigger() + ")\\s*(?:ขนาด|ที่|:)?\\s*" + CMP_BEFORE + "\\s*" + NUM
                + "\\s*" + (spec.unitRequired() ? unit : unit + "?") + "(?![a-z])\\s*" + CMP_AFTER, I);
        // แบบ 2: [คำเปรียบเทียบ] ตัวเลข หน่วย [คำเรียกหัวข้อ] [ขึ้นไป] — "16gb ram", "144hz ขึ้นไป", "1.5 กก."
        Pattern withUnit = Pattern.compile("(?<![\\w.])" + CMP_BEFORE + "\\s*" + NUM + "\\s*" + unit + "(?![a-z0-9])\\s*(?:" + spec.trigger() + ")?\\s*" + CMP_AFTER, I);
        for (Pattern p : List.of(withTrigger, withUnit)) {
            if (p == withUnit && !unitAloneIsEnough(spec, categoryKey)) {
                continue;
            }
            Matcher m = p.matcher(text);
            while (m.find()) {
                String unitText = m.group(3);
                Double factor = factorOf(spec, unitText);
                if (factor == null) {
                    break;
                }
                double value = Double.parseDouble(m.group(2)) * factor;
                Op op = opOf(m.group(1), m.group(4), spec.dflt());
                add(out, phrases, text, m, spec, op, value, describe(spec, op, value));
                m = p.matcher(text);
            }
        }
    }

    /** หน่วยที่บอกหัวข้อได้เองโดยไม่มีคำเรียก (Hz, นิ้ว, DPI, กก. ...) — GB เฉย ๆ ไม่พอ (RAM หรือ SSD) ใช้ extractBareCapacity แทน */
    private static boolean unitAloneIsEnough(NumSpec spec, String categoryKey) {
        return switch (spec.key()) {
            case "ram", "ssd", "vram", "read" -> false;
            case "watt" -> categoryKey != null && Set.of("Speaker", "Accessories", "Computer Hardware").contains(categoryKey);
            case "bus" -> false;
            case "battery" -> categoryKey != null && Set.of("Headphone", "Speaker").contains(categoryKey);
            case "warranty" -> false;
            default -> true;
        };
    }

    /** โน้ตบุ๊ค/คอมเซ็ต: "16gb" ไม่มีคำเรียก — ไม่เกิน 64GB ถือเป็น RAM, ตั้งแต่ 128GB (หรือ TB) ถือเป็นความจุ SSD */
    private static void extractBareCapacity(StringBuilder text, List<Constraint> out, List<String> phrases, String categoryKey) {
        if (categoryKey == null || !COMPUTERS.contains(categoryKey)) {
            return;
        }
        Pattern p = Pattern.compile("(?<![\\w.])" + CMP_BEFORE + "\\s*" + NUM + "\\s*(tb|gb)(?![a-z0-9])\\s*" + CMP_AFTER, I);
        Matcher m = p.matcher(text);
        while (m.find()) {
            double raw = Double.parseDouble(m.group(2));
            boolean tb = m.group(3).equalsIgnoreCase("tb");
            double gb = tb ? raw * 1000 : raw;
            // "rtx 4060 8gb" = หน่วยความจำการ์ดจอ ไม่ใช่ RAM เครื่อง
            String before = text.substring(Math.max(0, m.start() - 20), m.start());
            boolean gpuContext = !tb && GPU_CONTEXT_BEFORE.matcher(before).find();
            NumSpec spec = gpuContext ? numSpec("vram") : numSpec(gb <= 64 && !tb ? "ram" : "ssd");
            Op op = opOf(m.group(1), m.group(4), spec.dflt());
            add(out, phrases, text, m, spec, op, gb, describe(spec, op, gb));
            m = p.matcher(text);
        }
    }

    /**
     * ข้อความก่อน "8gb" บอกว่าเป็นการ์ดจอ: ชื่อซีรีส์/คำว่าการ์ดจอ หรือเลขรุ่น 4 หลัก (+ ti/super/xt) ชิดท้ายข้อความ
     * ใช้ find() แทน matches(".*...") และ \\s*+ (ไม่ย้อน) — ไม่มีการย้อนกลับหลายชั้น ข้อความยาวแค่ไหนก็จบเร็ว
     */
    static final Pattern GPU_CONTEXT_BEFORE =
            Pattern.compile("(?:rtx|gtx|\\brx\\b|\\barc\\b|การ์ดจอ|gpu|vram|\\d{4}(?:\\s*+(?:ti|super|xt))?)\\s*$");

    private static NumSpec numSpec(String key) {
        return NUM_SPECS.stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow();
    }

    /** "งบ 5k", "4k บาท" = จำนวนเงิน ไม่ใช่ความละเอียดจอ */
    private static boolean looksLikeMoney(StringBuilder text, int start, int end) {
        String before = text.substring(Math.max(0, start - 12), start);
        String after = text.substring(end, Math.min(text.length(), end + 8));
        return before.matches("(?s).*(งบ|ราคา|ไม่เกิน|ต่ำกว่า|ประมาณ|budget|under|below|price)\\s*$")
                || after.matches("(?s)^\\s*(บาท|baht|thb).*");
    }

    private static Double factorOf(NumSpec spec, String unitText) {
        if (spec.unitFactors().isEmpty()) {
            return 1.0;
        }
        if (unitText == null || unitText.isBlank()) {
            return 1.0; // หน่วยไม่บังคับ (RAM 16 = 16 GB)
        }
        String u = unitText.toLowerCase(Locale.ROOT).replaceAll("\\s", "");
        if (u.matches("แผ่น/นาที|แผ่นต่อนาที|หน้าต่อนาที|หน้า/นาที")) {
            return 1.0;
        }
        return spec.unitFactors().getOrDefault(u, spec.unitFactors().get(u.replace(".", "")));
    }

    private static Op opOf(String before, String after, Default dflt) {
        String b = before == null ? "" : before.trim();
        String a = after == null ? "" : after.trim();
        if (a.matches("ขึ้นไป|up|\\+|or more")) return Op.GE;
        if (a.matches("ลงมา|or less")) return Op.LE;
        return switch (b) {
            case "เกิน", "มากกว่า", "สูงกว่า", "more than", "greater than", "over", "above", ">" -> Op.GT;
            case "อย่างน้อย", "ไม่ต่ำกว่า", "ขั้นต่ำ", "ตั้งแต่", "at least", "min", "minimum", ">=" -> Op.GE;
            case "ไม่เกิน", "สูงสุด", "at most", "max", "maximum", "<=" -> Op.LE;
            case "ต่ำกว่า", "น้อยกว่า", "less than", "under", "below", "<" -> Op.LT;
            case "ประมาณ", "ราว", "about", "=" -> Op.EQ;
            default -> switch (dflt) {
                case GE -> Op.GE;
                case LE -> Op.LE;
                case EQ -> Op.EQ;
            };
        };
    }

    private static String describe(NumSpec spec, Op op, double value) {
        double shown = value;
        String unit = spec.unitName();
        if (spec.key().equals("weight") && value >= 1000) {
            shown = value / 1000;
            unit = "กก.";
        } else if (spec.key().equals("ssd") && value >= 1000) {
            shown = value / 1000;
            unit = "TB";
        }
        String num = shown == Math.rint(shown) ? String.valueOf((long) shown) : String.valueOf(shown);
        String word = switch (op) {
            case GT -> "มากกว่า";
            case GE -> "อย่างน้อย";
            case LT -> "น้อยกว่า";
            case LE -> "ไม่เกิน";
            case EQ -> spec.tolerance() > 0 ? "ประมาณ" : "เท่ากับ";
            case HAS -> "";
        };
        return spec.label() + " " + word + " " + num + (unit.isEmpty() ? "" : " " + unit);
    }

    private static void add(List<Constraint> out, List<String> phrases, StringBuilder text, Matcher m, NumSpec spec, Op op,
                            double value, String display) {
        out.add(new Constraint(spec.key(), spec.label(), op, value, spec.tolerance(), null, display));
        phrases.add(m.group().trim());
        blank(text, m.start(), m.end());
    }

    private static void blank(StringBuilder text, int start, int end) {
        for (int i = start; i < end; i++) {
            text.setCharAt(i, ' ');
        }
    }

    /** แทน $1 $2 ... ด้วยกลุ่มที่จับได้ (กลุ่มที่ไม่ได้จับ = ว่าง) แล้ว quote ค่าที่เป็นข้อความผู้ใช้ */
    private static String substitute(String template, Matcher m) {
        StringBuilder sb = new StringBuilder();
        Matcher g = Pattern.compile("\\$(\\d)").matcher(template);
        int last = 0;
        while (g.find()) {
            sb.append(template, last, g.start());
            int idx = Integer.parseInt(g.group(1));
            String v = idx <= m.groupCount() && m.group(idx) != null ? m.group(idx).toLowerCase(Locale.ROOT) : "";
            sb.append(v.replaceAll("[^a-z0-9ก-๙.%-]", ""));
            last = g.end();
        }
        return sb.append(template.substring(last)).toString();
    }

    private static List<Constraint> dedupe(List<Constraint> in) {
        List<Constraint> out = new ArrayList<>();
        for (Constraint c : in) {
            if (out.stream().noneMatch(o -> o.key().equals(c.key()) && o.op() == c.op()
                    && java.util.Objects.equals(o.number(), c.number()) && java.util.Objects.equals(o.valuePattern(), c.valuePattern()))) {
                out.add(c);
            }
        }
        return List.copyOf(out);
    }
}
