package com.itproject.backend.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * แยกสเปกสินค้า (ข้อความยาวก้อนเดียวใน products.specification) ออกเป็นหัวข้อสำหรับตารางเปรียบเทียบ
 *
 * สเปกแต่ละร้านเขียนไม่เหมือนกัน:
 *  - Advice: ค่าเรียงกันคั่นด้วย " / " ไม่มีชื่อหัวข้อ ("16.0 inch / Intel Core Ultra 5 322 / 16GB DDR5 / 512GB SSD")
 *  - Banana: คั่นด้วย "|" บางรายการมี "ชื่อ : ค่า" ("Sensor Resolution : Up to 4,800 DPI | Buttons : 6 Buttons")
 *  - JIB: "|" หรือย่อหน้าโฆษณาตามด้วย "• ชื่อ : ค่า" ("• หน่วยความจำ : 8GB GDDR7 • คอนเน็กเตอร์สำหรับจอภาพ : 3 x DisplayPort")
 * วิธี: อ่านคู่ "ชื่อ : ค่า" ก่อน (ตรงที่สุด) ไม่มีค่อยหาด้วย regex จากสเปก + ชื่อสินค้า
 * หาไม่เจอ = null (หน้าเว็บแสดง "ไม่มีข้อมูล") — ไม่เดา
 *
 * ประเภท (kind) มาจากหมวด; หมวด "Computer Hardware" แยกต่อจากคำนำหน้าชื่อสินค้า (VGA / CPU / RAM / MAINBOARD / ...)
 */
public final class SpecFields {

    /** ค่ายิ่งมากยิ่งดี / ยิ่งน้อยยิ่งดี / เทียบไม่ได้ (ข้อความ หรือมากน้อยไม่ได้แปลว่าดีกว่า) */
    public enum Better { HIGHER, LOWER, NONE }

    /** หัวข้อหนึ่งของสินค้าหนึ่งชิ้น: value = ข้อความที่แสดง, number = ค่าตัวเลขไว้เทียบ (null = ไม่มี) */
    public record Field(String key, String label, String value, Double number, Better better) {
    }

    /** คู่ "ชื่อ : ค่า" ที่อ่านได้จากสเปก (key ต้นฉบับ ไว้ใช้เป็นชื่อแถวเพิ่มเติม) */
    public record Pair(String key, String normKey, String value) {
    }

    /** ผลการแยก: หัวข้อตามประเภท (ตามลำดับ ค่าอาจเป็น null) + คู่ชื่อ:ค่าที่ไม่ตรงหัวข้อไหน */
    public record Result(String kind, List<Field> fields, List<Pair> extraPairs) {
    }

    private static final int MAX_VALUE = 60;
    private static final int I = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    // ===================== ประเภทสินค้า =====================

    public static final String GPU = "GPU", CPU = "CPU", RAM = "RAM", MAINBOARD = "MAINBOARD", PSU = "PSU",
            STORAGE = "STORAGE", HARDWARE = "HARDWARE";

    /** หมวดหลัก -> ประเภท; Computer Hardware แยกต่อด้วยชื่อสินค้า */
    static String kindOf(String category, String productName) {
        String c = category == null ? "" : category;
        if (!c.equals("Computer Hardware")) {
            return switch (c) {
                case "Computer / PC" -> "Computer Set";
                default -> c;
            };
        }
        String n = productName == null ? "" : productName.toUpperCase(Locale.ROOT);
        String head = n.contains("(") ? n.substring(0, n.indexOf('(')) : n;
        if (head.startsWith("VGA") || n.contains("การ์ดแสดงผล") || n.contains("การ์ดจอ") || head.contains("GRAPHICS CARD")) return GPU;
        if (head.startsWith("CPU") || n.contains("ซีพียู")) return CPU;
        if (head.startsWith("MAINBOARD") || n.contains("เมนบอร์ด")) return MAINBOARD;
        if (head.matches(".*\\bRAM\\b.*") || n.contains("(แรม")) return RAM;
        if (head.startsWith("POWER SUPPLY") || head.startsWith("PSU") || n.contains("พาวเวอร์ซัพพลาย")) return PSU;
        if (head.matches("^(SSD|HDD|M\\.2|HARDDISK|HARD DISK|\\d+\\s?(GB|TB) (HDD|SSD)).*") || n.contains("ฮาร์ดดิสก์")
                || n.contains("เอสเอสดี")) return STORAGE;
        return HARDWARE;
    }

    // ===================== หัวข้อของแต่ละประเภท =====================

    /** นิยามหัวข้อ: pairKeys = ชื่อหัวข้อในสเปกที่ถือว่าเป็นหัวข้อนี้ (เทียบแบบตัดช่องว่าง/ตัวพิมพ์เล็ก, "มีคำนี้อยู่") */
    private record Def(String key, String label, Better better, List<String> pairKeys, Function<Ctx, Val> extract) {
    }

    private record Val(String text, Double number) {
        static Val of(String text) {
            return text == null ? null : new Val(text, null);
        }

        static Val num(String text, Double number) {
            return text == null ? null : new Val(text, number);
        }
    }

    private static Def def(String key, String label, Better better, List<String> pairKeys, Function<Ctx, Val> extract) {
        return new Def(key, label, better, pairKeys, extract);
    }

    private static final Def WARRANTY = def("warranty", "การรับประกัน", Better.HIGHER, List.of("warranty", "รับประกัน"),
            SpecFields::warranty);

    private static final Map<String, List<Def>> DEFS = new LinkedHashMap<>();

    static {
        DEFS.put(GPU, List.of(
                def("gpuChip", "ชิปเซ็ต", Better.NONE, List.of("กราฟิกส์เอนจิน", "graphicsengine", "gpu", "chipset", "graphicsprocessor"),
                        SpecFields::gpuChip),
                def("vram", "หน่วยความจำ", Better.HIGHER, List.of("หน่วยความจำ", "memorysize", "videomemory", "vram", "memory"),
                        SpecFields::vram),
                def("vramType", "ชนิดหน่วยความจำ", Better.NONE, List.of("memorytype", "ชนิดหน่วยความจำ"), SpecFields::vramType),
                def("ports", "พอร์ตจอ", Better.NONE, List.of("คอนเน็กเตอร์", "ports", "output", "displayoutput", "พอร์ต", "connectors"),
                        SpecFields::gpuPorts),
                def("boost", "Boost Clock", Better.HIGHER, List.of("coreclock", "boostclock", "clock"), SpecFields::boostClock),
                WARRANTY));
        DEFS.put(CPU, List.of(
                def("cores", "คอร์ / เธรด", Better.HIGHER, List.of("cores", "threads", "คอร์"), SpecFields::cores),
                def("clock", "ความเร็ว", Better.HIGHER, List.of("clock", "frequency", "ความเร็ว"), SpecFields::cpuClock),
                def("socket", "ซ็อกเก็ต", Better.NONE, List.of("socket"), SpecFields::socket),
                def("cache", "แคช", Better.HIGHER, List.of("cache", "แคช"), SpecFields::cache),
                WARRANTY));
        DEFS.put(RAM, List.of(
                def("capacity", "ความจุ", Better.HIGHER, List.of("capacity", "ความจุ"), SpecFields::ramCapacity),
                def("ramType", "ชนิดแรม", Better.NONE, List.of("type", "ชนิด"), SpecFields::ddr),
                def("bus", "บัส", Better.HIGHER, List.of("bus", "speed", "frequency"), SpecFields::ramBus),
                def("latency", "CL (Latency)", Better.LOWER, List.of("latency", "cas"), SpecFields::latency),
                WARRANTY));
        DEFS.put(MAINBOARD, List.of(
                def("socket", "ซ็อกเก็ต", Better.NONE, List.of("socket"), SpecFields::socket),
                def("chipset", "ชิปเซ็ต", Better.NONE, List.of("chipset"), SpecFields::boardChipset),
                def("ramType", "ชนิดแรม", Better.NONE, List.of("memory", "หน่วยความจำ"), SpecFields::boardRam),
                def("m2", "สล็อต M.2", Better.HIGHER, List.of("m.2", "m2"), SpecFields::m2Slots),
                def("form", "ขนาดบอร์ด", Better.NONE, List.of("formfactor"), SpecFields::formFactor),
                WARRANTY));
        DEFS.put(PSU, List.of(
                def("watt", "กำลังไฟ", Better.HIGHER, List.of("wattage", "power", "กำลังไฟ"), SpecFields::psuWatt),
                def("efficiency", "มาตรฐาน 80 Plus", Better.NONE, List.of("efficiency", "80plus"), SpecFields::plus80),
                def("modular", "สายแบบถอดได้", Better.NONE, List.of("modular"), SpecFields::modular),
                def("form", "ขนาด", Better.NONE, List.of("formfactor"), SpecFields::psuForm),
                WARRANTY));
        DEFS.put(STORAGE, List.of(
                def("capacity", "ความจุ", Better.HIGHER, List.of("capacity", "ความจุ"), SpecFields::driveCapacity),
                def("driveType", "ชนิด", Better.NONE, List.of("interface", "formfactor"), SpecFields::driveType),
                def("read", "ความเร็วอ่าน", Better.HIGHER, List.of("read", "อ่าน"), SpecFields::readSpeed),
                WARRANTY));
        DEFS.put(HARDWARE, List.of(WARRANTY));
        DEFS.put("Notebook", List.of(
                def("cpu", "CPU", Better.NONE, List.of("processor", "cpu", "ซีพียู", "หน่วยประมวลผล"), SpecFields::notebookCpu),
                def("ram", "RAM", Better.HIGHER, List.of("memory", "ram", "หน่วยความจำ"), SpecFields::ram),
                def("ssd", "SSD", Better.HIGHER, List.of("storage", "ssd", "harddisk", "ความจุ"), SpecFields::ssd),
                def("screen", "จอ", Better.NONE, List.of("display", "screen", "หน้าจอ", "จอภาพ"), SpecFields::screenSegment),
                def("gpu", "การ์ดจอ", Better.NONE, List.of("graphic", "การ์ดจอ", "vga"), SpecFields::notebookGpu),
                def("weight", "น้ำหนัก", Better.LOWER, List.of("weight", "น้ำหนัก"), SpecFields::weightKg),
                def("os", "ระบบปฏิบัติการ", Better.NONE, List.of("operatingsystem", "os", "ระบบปฏิบัติการ"), SpecFields::os),
                WARRANTY));
        DEFS.put("Computer Set", List.of(
                def("cpu", "CPU", Better.NONE, List.of("processor", "cpu", "ซีพียู"), SpecFields::setCpu),
                def("gpu", "การ์ดจอ", Better.NONE, List.of("graphic", "vga", "การ์ดจอ"), SpecFields::setGpu),
                def("ram", "RAM", Better.HIGHER, List.of("memory", "ram"), SpecFields::ram),
                def("ssd", "SSD", Better.HIGHER, List.of("storage", "ssd"), SpecFields::ssd),
                def("chipset", "เมนบอร์ด", Better.NONE, List.of("mainboard", "motherboard"), SpecFields::boardChipset),
                WARRANTY));
        DEFS.put("Mouse", List.of(
                def("dpi", "DPI", Better.HIGHER, List.of("dpi", "resolution", "ความละเอียด"), SpecFields::dpi),
                def("connection", "การเชื่อมต่อ", Better.NONE,
                        List.of("connectivity", "connection", "การเชื่อมต่อ", "wirelesstechnology", "interface"), SpecFields::connection),
                def("buttons", "จำนวนปุ่ม", Better.NONE, List.of("buttons", "ปุ่ม"), SpecFields::buttons),
                def("sensor", "เซ็นเซอร์", Better.NONE, List.of("sensor", "เซ็นเซอร์"), SpecFields::sensor),
                def("polling", "Polling Rate", Better.HIGHER, List.of("pollingrate", "polling"), SpecFields::polling),
                def("weight", "น้ำหนัก", Better.NONE, List.of("weight", "น้ำหนัก"), SpecFields::weightGram),
                WARRANTY));
        DEFS.put("Keyboard", List.of(
                def("layout", "ขนาด / จำนวนปุ่ม", Better.NONE, List.of("layout", "keys", "formfactor", "จำนวนปุ่ม"), SpecFields::keyboardLayout),
                def("switch", "สวิตช์", Better.NONE, List.of("switch", "สวิตช์"), SpecFields::keyboardSwitch),
                def("connection", "การเชื่อมต่อ", Better.NONE, List.of("connectivity", "connection", "การเชื่อมต่อ", "interface"),
                        SpecFields::connection),
                def("lighting", "ไฟ", Better.NONE, List.of("lighting", "backlight", "ไฟ"), SpecFields::lighting),
                WARRANTY));
        DEFS.put("Headphone", List.of(
                def("type", "รูปแบบ", Better.NONE, List.of("type", "formfactor", "รูปแบบ"),
                        c -> Val.of(SpecHighlights.headphoneType(c.text()))),
                def("connection", "การเชื่อมต่อ", Better.NONE, List.of("connectivity", "connection", "การเชื่อมต่อ"), SpecFields::connection),
                def("driver", "ไดรเวอร์", Better.NONE, List.of("driver", "ไดรเวอร์"), SpecFields::driver),
                def("battery", "แบตเตอรี่", Better.HIGHER, List.of("battery", "playtime", "แบตเตอรี่"), SpecFields::batteryHours),
                def("anc", "ตัดเสียงรบกวน (ANC)", Better.NONE, List.of("anc", "noisecancel"), SpecFields::anc),
                def("mic", "ไมโครโฟน", Better.NONE, List.of("microphone", "mic", "ไมโครโฟน"), SpecFields::mic),
                WARRANTY));
        DEFS.put("Speaker", List.of(
                def("watt", "กำลังขับ", Better.HIGHER, List.of("power", "output", "กำลังขับ"), SpecFields::speakerWatt),
                def("connection", "การเชื่อมต่อ", Better.NONE, List.of("connectivity", "connection", "การเชื่อมต่อ"), SpecFields::connection),
                def("battery", "แบตเตอรี่", Better.HIGHER, List.of("battery", "playtime", "แบตเตอรี่"), SpecFields::batteryHours),
                def("ipx", "กันน้ำ", Better.NONE, List.of("waterproof", "กันน้ำ"), c -> Val.of(SpecHighlights.ipx(c.text()))),
                WARRANTY));
        DEFS.put("Monitor", List.of(
                def("size", "ขนาดจอ", Better.NONE, List.of("size", "ขนาด"), SpecFields::screenSize),
                def("resolution", "ความละเอียด", Better.NONE, List.of("resolution", "ความละเอียด"), SpecFields::resolution),
                def("refresh", "รีเฟรชเรต", Better.HIGHER, List.of("refresh", "รีเฟรช"), SpecFields::refresh),
                def("panel", "ชนิดพาเนล", Better.NONE, List.of("panel", "พาเนล"), SpecFields::panel),
                def("response", "Response Time", Better.LOWER, List.of("response"), SpecFields::responseMs),
                WARRANTY));
        DEFS.put("Printer", List.of(
                def("printerType", "ชนิด", Better.NONE, List.of("printtechnology", "type"), c -> Val.of(SpecHighlights.printerType(c.text()))),
                def("functions", "ฟังก์ชัน", Better.NONE, List.of("function", "ฟังก์ชัน"), SpecFields::printerFunctions),
                def("speed", "ความเร็วพิมพ์", Better.HIGHER, List.of("speed", "ความเร็ว"), SpecFields::ppm),
                def("printDpi", "ความละเอียด", Better.NONE, List.of("resolution", "ความละเอียด"), c -> Val.of(SpecHighlights.printDpi(c.text()))),
                def("wifi", "Wi-Fi", Better.NONE, List.of("wireless", "wifi"), SpecFields::wifi),
                WARRANTY));
        DEFS.put("Mouse Pad", List.of(
                def("size", "ขนาด", Better.NONE, List.of("size", "dimension", "ขนาด"), c -> Val.of(SpecHighlights.padSize(c.text()))),
                def("surface", "พื้นผิว", Better.NONE, List.of("surface", "พื้นผิว"), c -> Val.of(SpecHighlights.padSurface(c.text()))),
                def("thickness", "ความหนา", Better.NONE, List.of("thickness", "ความหนา"), SpecFields::thickness),
                WARRANTY));
        DEFS.put("Accessories", List.of(
                def("port", "พอร์ต", Better.NONE, List.of("port", "interface", "พอร์ต"), c -> Val.of(SpecHighlights.port(c.text()))),
                def("watt", "กำลังไฟ", Better.HIGHER, List.of("power", "output", "กำลังไฟ"), SpecFields::speakerWatt),
                def("connection", "การเชื่อมต่อ", Better.NONE, List.of("connectivity", "connection", "การเชื่อมต่อ"), SpecFields::connection),
                WARRANTY));
    }

    private SpecFields() {
    }

    /** แยกสเปกของสินค้าหนึ่งชิ้น */
    public static Result of(String category, String productName, String specification) {
        String kind = kindOf(category, productName);
        Ctx ctx = new Ctx(nz(productName), nz(specification));
        List<Def> defs = DEFS.getOrDefault(kind, List.of(WARRANTY));
        List<Field> fields = new ArrayList<>();
        Set<String> usedPairKeys = new LinkedHashSet<>();
        for (Def d : defs) {
            Val v;
            try {
                v = d.extract().apply(ctx);
            } catch (RuntimeException e) {
                v = null;
            }
            String text = v == null ? null : clip(v.text());
            Double number = v == null || text == null ? null : v.number();
            fields.add(new Field(d.key(), d.label(), text, number, d.better()));
            usedPairKeys.addAll(d.pairKeys());
        }
        List<Pair> extras = ctx.pairs().stream()
                .filter(p -> usedPairKeys.stream().noneMatch(k -> p.normKey().contains(norm(k))))
                .toList();
        return new Result(kind, fields, extras);
    }

    /** ส่วนย่อยที่ยาวเกินนี้ถือเป็นย่อหน้าโฆษณา ไม่ใช่หัวข้อสเปก */
    private static final int MAX_STRUCTURED_SEGMENT = 80;

    /**
     * ส่วนที่เป็น "หัวข้อสเปก" ของข้อความสเปก: คู่ "ชื่อ : ค่า" + ส่วนสั้น ๆ ที่คั่นด้วย / | •
     * (ตัดย่อหน้าโฆษณายาว ๆ ของ JIB ออก) — ใช้ให้คะแนนคุณสมบัติ: เจอในหัวข้อสเปก = เชื่อได้มากกว่าเจอในคำโฆษณา
     */
    public static String structuredText(String specification) {
        Ctx ctx = new Ctx("", nz(specification));
        StringBuilder sb = new StringBuilder();
        for (String s : ctx.segments) {
            if (s.length() <= MAX_STRUCTURED_SEGMENT || PAIR.matcher(s).matches()) {
                sb.append(s).append(" | ");
            }
        }
        return sb.toString();
    }

    /** การเชื่อมต่อแบบรวม ("Bluetooth / Wireless 2.4GHz / มีสาย") จากสเปก + ชื่อ; ไม่มีข้อมูล = null */
    public static String connectionOf(String productName, String specification) {
        Val v = connection(new Ctx(nz(productName), nz(specification)));
        return v == null ? null : v.text();
    }

    /** ค่าตัวเลขของหัวข้อ (เช่น "refresh", "weight") ตามประเภทสินค้า; ไม่มี = null */
    public static Double numberOf(String category, String productName, String specification, String key) {
        return of(category, productName, specification).fields().stream()
                .filter(f -> f.key().equals(key))
                .map(Field::number)
                .filter(java.util.Objects::nonNull)
                .findFirst().orElse(null);
    }

    // ===================== ข้อความของสินค้า =====================

    /** แบ่งหัวข้อ: "|" (Banana/JIB) และ "•" (JIB) — " / " อยู่ในค่าได้ ("Wired USB / 2.4 GHz / Bluetooth") จึงยังไม่แบ่ง */
    /** ตัวเลขติดกัน 2 หลักขึ้นไป — ใช้ find แทน matches(".*\\d{2,}.*") ที่ต้องย้อนลองหลายรอบ */
    private static final Pattern TWO_DIGITS = Pattern.compile("\\d{2}");
    private static final Pattern HDMI_COUNTED = Pattern.compile("\\d\\s*(?:x\\s*)?HDMI", I);
    private static final Pattern HDMI_WORD = Pattern.compile("\\bHDMI\\b", I);
    private static final Pattern ITEM_SPLIT = Pattern.compile("\\||•|\\n");
    /** สเปกของ Advice คั่นค่าด้วย " / " (ไม่มีชื่อหัวข้อ) */
    private static final Pattern SLASH_SPLIT = Pattern.compile("\\s+/\\s+");
    private static final Pattern PAIR = Pattern.compile("^\\s*([^:：]{2,40}?)\\s*[:：]\\s*(.+?)\\s*$");

    /** สเปก + ชื่อของสินค้าหนึ่งชิ้น พร้อมส่วนย่อย (segment) และคู่ "ชื่อ : ค่า" ที่อ่านได้ */
    static final class Ctx {
        private final String name;
        private final String spec;
        private final List<String> segments = new ArrayList<>();
        private final List<Pair> pairs = new ArrayList<>();

        Ctx(String name, String spec) {
            this.name = name;
            this.spec = spec;
            for (String raw : ITEM_SPLIT.split(spec)) {
                String s = raw.trim();
                if (s.isEmpty()) continue;
                Matcher m = PAIR.matcher(s);
                // ชื่อหัวข้อที่มีตัวเลข (เช่น "เล่นได้นาน 52 ชั่วโมง: ...") = ประโยค ไม่ใช่ชื่อหัวข้อ
                // ชื่อหัวข้อมี "/" = หลายค่าคั่น " / " (Advice: "Bluetooth 5.3 / Playing time: up to 50 hours") -> แบ่งก่อน
                if (m.matches() && !TWO_DIGITS.matcher(m.group(1)).find() && !m.group(1).contains("/")) {
                    addPair(m, s);
                    continue;
                }
                for (String part : SLASH_SPLIT.split(s)) {
                    if (part.isBlank()) continue;
                    Matcher pm = PAIR.matcher(part);
                    if (pm.matches() && !TWO_DIGITS.matcher(pm.group(1)).find()) {
                        addPair(pm, part.trim());
                    } else {
                        segments.add(part.trim());
                    }
                }
            }
        }

        private void addPair(Matcher m, String segment) {
            pairs.add(new Pair(m.group(1).trim(), norm(m.group(1)), m.group(2).trim()));
            segments.add(segment);
        }

        SpecHighlights.Text text() {
            return new SpecHighlights.Text(name, spec, "");
        }

        String all() {
            return spec + " | " + name;
        }

        String name() {
            return name;
        }

        List<Pair> pairs() {
            return pairs;
        }

        /** ค่าของคู่ "ชื่อ : ค่า" ตัวแรกที่ชื่อมีคำใดคำหนึ่ง */
        String pair(String... keys) {
            for (Pair p : pairs) {
                for (String k : keys) {
                    if (p.normKey().contains(norm(k))) return p.value();
                }
            }
            return null;
        }

        /** ส่วนย่อยแรกของสเปกที่ตรง pattern (สเปกแบบไม่มีชื่อหัวข้อของ Advice/Banana) */
        String segment(Pattern p) {
            for (String s : segments) {
                if (p.matcher(s).find()) return s;
            }
            return null;
        }
    }

    // ===================== กฎแต่ละหัวข้อ =====================

    private static final Pattern GPU_CHIP = Pattern.compile(
            "\\b(RTX\\s?PRO\\s?\\d{4}|RTX\\s?A\\d{3,4}|RTX\\s?\\d{4}(?:\\s?Ti)?(?:\\s?SUPER)?|GTX\\s?\\d{3,4}(?:\\s?Ti)?(?:\\s?SUPER)?"
                    + "|RX\\s?\\d{4}(?:\\s?XTX|\\s?XT|\\s?GRE)?|Arc\\s+(?:Pro\\s+)?[AB]\\d{2,3}|GT\\s?\\d{3,4})\\b", I);

    static Val gpuChip(Ctx c) {
        String pair = c.pair("กราฟิกส์เอนจิน", "graphicsengine", "graphicsprocessor", "chipset");
        String src = pair != null ? pair + " | " + c.all() : c.all();
        Matcher m = GPU_CHIP.matcher(src);
        if (!m.find()) return Val.of(pair);
        String chip = m.group(1).toUpperCase(Locale.ROOT).replaceAll("\\s+", " ")
                .replaceAll("^(RTX|GTX|RX|GT)(?=\\d)", "$1 ").replaceAll("(\\d)(TI|XT|GRE|SUPER)", "$1 $2")
                .replace(" TI", " Ti").replace("ARC ", "Arc ").replace("PRO", "Pro");
        String vendor = chip.startsWith("RX") ? "Radeon " : chip.startsWith("Arc") ? "Intel " : "GeForce ";
        if (chip.startsWith("RTX Pro") || chip.startsWith("RTX A")) vendor = "NVIDIA ";
        return Val.of(vendor + chip);
    }

    private static final Pattern VRAM = Pattern.compile("\\b(\\d{1,2})\\s?GB?\\s*(?:G?DDR\\d|GD\\d|HBM)", I);
    private static final Pattern VRAM_NAME = Pattern.compile("(?:-\\s*|\\b)(\\d{1,2})\\s?GB\\b", I);
    private static final Pattern VRAM_SHORT = Pattern.compile("\\b(\\d{1,2})G(?:D\\d)", I);

    static Val vram(Ctx c) {
        String pair = c.pair("หน่วยความจำ", "memorysize", "videomemory", "vram");
        Integer gb = null;
        if (pair != null) gb = firstInt(VRAM_NAME, pair);
        if (gb == null) gb = firstInt(VRAM, c.all());
        if (gb == null) gb = firstInt(VRAM_SHORT, c.name());
        if (gb == null) gb = firstInt(VRAM_NAME, c.name());
        return gb == null || gb < 1 || gb > 96 ? null : Val.num(gb + " GB", gb.doubleValue());
    }

    private static final Pattern VRAM_TYPE = Pattern.compile("\\b(G?DDR\\dX?|HBM\\d?)\\b|\\bGD(\\d)(X?)\\b", I);

    static Val vramType(Ctx c) {
        Matcher m = VRAM_TYPE.matcher(c.all());
        while (m.find()) {
            if (m.group(1) != null) {
                String t = m.group(1).toUpperCase(Locale.ROOT);
                if (t.startsWith("G") || t.startsWith("HBM")) return Val.of(t);
            } else {
                return Val.of("GDDR" + m.group(2) + m.group(3).toUpperCase(Locale.ROOT));
            }
        }
        return null;
    }

    private static final Pattern PORTS_INLINE = Pattern.compile("\\bPorts?\\b\\s*(?::\\s*)?([0-9xX +,DPHMIdisplayporthdmi]{3,40})", I);
    private static final Pattern PORT_COUNT = Pattern.compile("(\\d)\\s*(?:x\\s*)?(DisplayPort|DP|HDMI)\\b", I);

    static Val gpuPorts(Ctx c) {
        String pair = c.pair("คอนเน็กเตอร์", "displayoutput", "ports", "output", "connectors");
        String src = pair != null ? pair : null;
        if (src == null) {
            Matcher m = PORTS_INLINE.matcher(c.all());
            if (m.find()) src = m.group(1);
        }
        // ไม่มีหัวข้อพอร์ต -> หาจำนวนพอร์ตจากทั้งสเปก ("3 x DisplayPort, 1 x HDMI", Advice "2xHDMI / 1xDp")
        if (src == null && PORT_COUNT.matcher(c.spec).find()) src = c.spec;
        if (src == null) return null;
        // "3 x DisplayPort, 1 x HDMI" / "3DP+HDMI" -> "3x DisplayPort, 1x HDMI"
        List<String> parts = new ArrayList<>();
        Matcher m = PORT_COUNT.matcher(src);
        while (m.find()) parts.add(m.group(1) + "x " + (m.group(2).equalsIgnoreCase("HDMI") ? "HDMI" : "DisplayPort"));
        if (!HDMI_COUNTED.matcher(src).find() && HDMI_WORD.matcher(src).find()) parts.add("1x HDMI");
        return Val.of(parts.isEmpty() ? src.trim() : String.join(", ", parts));
    }

    private static final Pattern BOOST = Pattern.compile("Boost\\s*(?:Clock\\s*)?(?:[:：]\\s*)?(?:up\\s*to\\s*)?(\\d{4})\\s?MHz", I);

    static Val boostClock(Ctx c) {
        Integer mhz = firstInt(BOOST, c.all());
        return mhz == null ? null : Val.num(mhz + " MHz", mhz.doubleValue());
    }

    private static final Pattern CORES_THREADS = Pattern.compile("\\b(\\d{1,3})\\s?C\\s*(?:/\\s*)?(\\d{1,3})\\s?T\\b", I);
    private static final Pattern CORES = Pattern.compile("(\\d{1,3})\\s*(?:Cores?|คอร์)", I);
    private static final Pattern THREADS = Pattern.compile("(\\d{1,3})\\s*(?:Threads?|เธรด)", I);

    static Val cores(Ctx c) {
        Matcher m = CORES_THREADS.matcher(c.all());
        if (m.find()) {
            int cores = Integer.parseInt(m.group(1));
            return Val.num(cores + " คอร์ / " + m.group(2) + " เธรด", (double) cores);
        }
        Integer cores = firstInt(CORES, c.all());
        if (cores == null) return null;
        Integer threads = firstInt(THREADS, c.all());
        return Val.num(cores + " คอร์" + (threads == null ? "" : " / " + threads + " เธรด"), cores.doubleValue());
    }

    private static final Pattern CLOCK_RANGE = Pattern.compile("(\\d\\.\\d{1,2})\\s*-\\s*(\\d\\.\\d{1,2})\\s?GHz", I);
    private static final Pattern CLOCK = Pattern.compile("(\\d\\.\\d{1,2})\\s?GHz", I);

    static Val cpuClock(Ctx c) {
        Matcher m = CLOCK_RANGE.matcher(c.all());
        if (m.find()) return Val.num(m.group(1) + "–" + m.group(2) + " GHz", Double.parseDouble(m.group(2)));
        m = CLOCK.matcher(c.all());
        double max = 0;
        String best = null;
        while (m.find()) {
            double v = Double.parseDouble(m.group(1));
            if (v > max) {
                max = v;
                best = m.group(1);
            }
        }
        return best == null ? null : Val.num(best + " GHz", max);
    }

    private static final Pattern SOCKET = Pattern.compile(
            "SOCKET\\s*(?:LGA\\s?)?(\\d{4}|AM\\d|STR\\d|TR\\d|FM2\\+?)|\\bLGA\\s?(\\d{4})\\b|\\b(AM[45])\\b|^[A-Z ]+\\((\\d{4}|AM\\d)\\)", I);

    static Val socket(Ctx c) {
        String pair = c.pair("socket");
        Matcher m = SOCKET.matcher((pair == null ? "" : "Socket " + pair + " | ") + c.name() + " | " + c.all());
        if (!m.find()) return Val.of(pair);
        for (int g = 1; g <= 4; g++) {
            String v = m.group(g);
            if (v != null) return Val.of(v.matches("\\d{4}") ? "LGA " + v : v.toUpperCase(Locale.ROOT));
        }
        return null;
    }

    private static final Pattern CACHE = Pattern.compile("\\b(\\d{1,3})\\s?MB\\b(?!/s)", I);

    static Val cache(Ctx c) {
        Integer mb = firstInt(CACHE, c.all());
        return mb == null ? null : Val.num(mb + " MB", mb.doubleValue());
    }

    private static final Pattern RAM_KIT = Pattern.compile("\\((\\d{1,2})\\s?GB?\\s?[xX]\\s?(\\d)\\)|\\((\\d) PACK\\)", I);

    static Val ramCapacity(Ctx c) {
        Integer gb = firstInt(Pattern.compile("\\b(\\d{1,3})\\s?GB\\b", I), c.name());
        if (gb == null) gb = firstInt(Pattern.compile("\\b(\\d{1,3})\\s?GB\\b", I), c.all());
        if (gb == null) return null;
        Matcher kit = RAM_KIT.matcher(c.all());
        String suffix = "";
        if (kit.find()) {
            suffix = kit.group(1) != null ? " (" + kit.group(1) + "GB x " + kit.group(2) + ")" : " (" + kit.group(3) + " แถว)";
        }
        return Val.num(gb + " GB" + suffix, gb.doubleValue());
    }

    private static final Pattern DDR = Pattern.compile("\\b(LP)?DDR(\\d)(X)?\\b", I);

    static Val ddr(Ctx c) {
        Matcher m = DDR.matcher(c.all());
        return m.find() ? Val.of((m.group(1) == null ? "" : "LP") + "DDR" + m.group(2) + (m.group(3) == null ? "" : "X")) : null;
    }

    private static final Pattern RAM_BUS = Pattern.compile("(?:Bus\\s*|DDR\\d\\s*\\(|DDR\\d\\s*/|DDR\\d[ -])(\\d{4})|\\b(\\d{4})\\s?(?:MHz|MT/s|Mbps)", I);

    static Val ramBus(Ctx c) {
        Matcher m = RAM_BUS.matcher(c.name() + " | " + c.all());
        while (m.find()) {
            String v = m.group(1) != null ? m.group(1) : m.group(2);
            int mhz = Integer.parseInt(v);
            if (mhz >= 1066 && mhz <= 12000) return Val.num(mhz + " MHz", (double) mhz);
        }
        return null;
    }

    static Val latency(Ctx c) {
        Integer cl = firstInt(Pattern.compile("\\bC(?:L)?(\\d{2})\\b", I), c.all());
        return cl == null || cl < 10 || cl > 60 ? null : Val.num("CL" + cl, cl.doubleValue());
    }

    private static final Pattern CHIPSET = Pattern.compile("\\b([ABHXZW]\\d{3}E?)(?=M\\b|M-|M\\.|\\b|-|I\\b)", I);

    static Val boardChipset(Ctx c) {
        String pair = c.pair("chipset", "mainboard", "motherboard");
        Matcher m = CHIPSET.matcher((pair == null ? "" : pair + " | ") + c.name() + " | " + c.all());
        while (m.find()) {
            String v = m.group(1).toUpperCase(Locale.ROOT);
            // "A520" "B760" "X870E" — ตัดเลขที่ไม่ใช่ชิปเซ็ต (เช่น H100 ไม่มีในเมนบอร์ด) ด้วยช่วงที่พบจริง
            int n = Integer.parseInt(v.replaceAll("\\D", ""));
            if (n >= 300 && n <= 999) return Val.of(v);
        }
        return null;
    }

    static Val boardRam(Ctx c) {
        Matcher m = Pattern.compile("(\\d)\\s?x\\s?(DDR\\d)", I).matcher(c.all());
        if (m.find()) return Val.of(m.group(2).toUpperCase(Locale.ROOT) + " (" + m.group(1) + " สล็อต)");
        return ddr(c);
    }

    static Val m2Slots(Ctx c) {
        Integer n = firstInt(Pattern.compile("(\\d)\\s?x\\s?M\\.2", I), c.all());
        return n == null ? null : Val.num(n + " สล็อต", n.doubleValue());
    }

    private static final Pattern FORM = Pattern.compile("(E-ATX|Micro[\\s-]?ATX|M-ATX|mATX|Mini[\\s-]?ITX|ATX)", I);

    static Val formFactor(Ctx c) {
        Matcher m = FORM.matcher(c.all());
        if (!m.find()) return null;
        String v = m.group(1).toUpperCase(Locale.ROOT).replaceAll("\\s", "-");
        if (v.matches("MICRO-?ATX|M-ATX|MATX")) return Val.of("Micro-ATX");
        if (v.matches("MINI-?ITX")) return Val.of("Mini-ITX");
        return Val.of(v);
    }

    static Val psuWatt(Ctx c) {
        Integer w = firstInt(Pattern.compile("\\b(\\d{3,4})\\s?W(?:att)?\\b", I), c.name() + " | " + c.all());
        return w == null ? null : Val.num(w + " W", w.doubleValue());
    }

    static Val plus80(Ctx c) {
        Matcher m = Pattern.compile("80\\s?\\+?\\s?PLUS\\s*(Titanium|Platinum|Gold|Silver|Bronze|White|Standard)?|80\\+\\s*(Titanium|Platinum|Gold|Silver|Bronze|White)", I)
                .matcher(c.all());
        if (!m.find()) return null;
        String level = m.group(1) != null ? m.group(1) : m.group(2);
        return Val.of("80 Plus" + (level == null ? "" : " " + capitalize(level)));
    }

    static Val modular(Ctx c) {
        Matcher m = Pattern.compile("(Full(?:y)?[\\s-]?Modular|Semi[\\s-]?Modular|Non[\\s-]?Modular)", I).matcher(c.all());
        if (!m.find()) return null;
        String v = m.group(1).toLowerCase(Locale.ROOT);
        return Val.of(v.startsWith("full") ? "ถอดได้ทั้งหมด (Full Modular)" : v.startsWith("semi") ? "ถอดได้บางส่วน (Semi Modular)" : "ถอดไม่ได้");
    }

    static Val psuForm(Ctx c) {
        Matcher m = Pattern.compile("\\b(SFX-L|SFX|ATX(?:\\s?3\\.\\d)?)\\b", I).matcher(c.all());
        return m.find() ? Val.of(m.group(1).toUpperCase(Locale.ROOT)) : null;
    }

    private static final Pattern CAPACITY = Pattern.compile("\\b(\\d{1,4}(?:\\.\\d)?)\\s?(GB|TB)\\b", I);

    static Val driveCapacity(Ctx c) {
        Matcher m = CAPACITY.matcher(c.name() + " | " + c.all());
        if (!m.find()) return null;
        return capacityVal(m.group(1), m.group(2));
    }

    static Val driveType(Ctx c) {
        String s = c.all();
        if (s.matches("(?is).*\\bNVMe\\b.*")) {
            Matcher gen = Pattern.compile("PCIe\\s?(?:Gen\\s?)?(\\d)(?:\\.0)?", I).matcher(s);
            return Val.of("M.2 NVMe" + (gen.find() ? " PCIe " + gen.group(1) + ".0" : ""));
        }
        if (s.matches("(?is).*\\bM\\.2\\b.*")) return Val.of("M.2 SATA");
        if (s.matches("(?is).*\\bHDD\\b.*|.*RPM.*")) return Val.of("HDD");
        if (s.matches("(?is).*\\bSATA\\b.*")) return Val.of("SATA SSD");
        return null;
    }

    static Val readSpeed(Ctx c) {
        Integer v = firstInt(Pattern.compile("(?:Read|อ่าน)[^\\d]{0,20}([\\d,]{3,6})\\s?MB/s", I), c.all());
        return v == null ? null : Val.num(String.format(Locale.ROOT, "%,d MB/s", v), v.doubleValue());
    }

    private static final Pattern NB_CPU = Pattern.compile("(Intel|AMD|Ryzen|Core\\s|Apple\\s+M\\d|Snapdragon|Celeron|Pentium|MediaTek)", I);

    static Val notebookCpu(Ctx c) {
        String pair = c.pair("processor", "cpu", "ซีพียู", "หน่วยประมวลผล");
        String seg = pair != null ? pair : c.segment(NB_CPU);
        if (seg == null) {
            String h = SpecHighlights.cpu(c.text());
            return Val.of(h);
        }
        return Val.of(seg.replaceAll("\\((?:AI PC|AI)\\)", "").trim());
    }

    static Val ram(Ctx c) {
        SpecExtractor.ProductSpec spec = SpecExtractor.extract(c.name(), c.pair("memory", "ram", "หน่วยความจำ") != null
                ? "RAM " + c.pair("memory", "ram", "หน่วยความจำ") + " | " + c.all() : c.all());
        Integer gb = spec.ramGb();
        if (gb == null) return null;
        Val type = ddr(c);
        return Val.num(gb + " GB" + (type == null ? "" : " " + type.text()), gb.doubleValue());
    }

    private static final Pattern SSD = Pattern.compile(
            "\\b(\\d{3,4}|\\d(?:\\.\\d)?)\\s?(GB|TB)\\b(?=[^/|•]{0,25}(?:SSD|NVMe|M\\.2|PCIe))|(?:M\\.2|SSD|NVMe)\\s+(\\d{3,4}|\\d)\\s?(GB|TB)\\b", I);

    static Val ssd(Ctx c) {
        Matcher m = SSD.matcher(c.all());
        if (!m.find()) return null;
        return m.group(1) != null ? capacityVal(m.group(1), m.group(2)) : capacityVal(m.group(3), m.group(4));
    }

    private static final Pattern SCREEN = Pattern.compile("\\b(\\d{2}(?:\\.\\d)?)\\s?(?:\"|inch|นิ้ว|”)", I);

    static Val screenSegment(Ctx c) {
        String pair = c.pair("display", "screen", "หน้าจอ", "จอภาพ");
        String seg = pair != null ? pair : c.segment(SCREEN);
        if (seg == null) return null;
        Matcher m = SCREEN.matcher(seg);
        // Advice เขียนแค่ "16.0 inch" -> "16.0 นิ้ว"; JIB มีรายละเอียด ("14.0\" WUXGA (1920 x 1200) IPS 60Hz") -> แสดงทั้งส่วน
        if (m.find() && seg.trim().matches("(?iu)\\d{2}(\\.\\d)?\\s?(\"|inch|นิ้ว|”)")) return Val.of(m.group(1) + " นิ้ว");
        return Val.of(seg.replace("inch", "นิ้ว"));
    }

    private static final Pattern NB_GPU = Pattern.compile("(Graphics|RTX|GTX|Radeon|Iris|\\bArc\\b|GeForce|Adreno|\\bUHD\\b)", I);

    static Val notebookGpu(Ctx c) {
        String pair = c.pair("graphic", "การ์ดจอ", "vga");
        String seg = pair != null ? pair : c.segment(NB_GPU);
        if (seg == null) return null;
        if (seg.matches("(?i)\\s*Integrated Graphics\\s*")) return Val.of("การ์ดจอออนบอร์ด (Integrated)");
        return Val.of(seg);
    }

    static Val weightKg(Ctx c) {
        Matcher m = Pattern.compile("(\\d(?:\\.\\d{1,2})?)\\s?(?:kg|กก\\.?|กิโลกรัม)", I).matcher(c.all());
        if (!m.find()) return null;
        double kg = Double.parseDouble(m.group(1));
        return kg <= 0 || kg > 6 ? null : Val.num(m.group(1) + " kg", kg);
    }

    private static final Pattern OS = Pattern.compile("(Windows\\s?1\\d[\\w ]*|Win\\s?1\\d[\\w ]*|macOS|Chrome\\s?OS|FreeDOS|Free DOS|No OS|Without OS|Ubuntu)", I);

    static Val os(Ctx c) {
        String pair = c.pair("operatingsystem", "ระบบปฏิบัติการ");
        Matcher m = OS.matcher(pair != null ? pair : c.all());
        if (!m.find()) return null;
        String v = m.group(1).trim().replaceAll("(?i)^Win\\s?(1\\d)", "Windows $1");
        return Val.of(v.length() > 24 ? v.substring(0, 24).trim() : v);
    }

    private static final Pattern SET_CPU = Pattern.compile(
            "(Intel\\s+Core\\s+(?:Ultra\\s+)?\\w+[- ]?\\w*|ULTRA\\s+\\d\\s+\\d{3}[A-Z]{0,2}|\\bI[3579][- ]\\d{4,5}[A-Z]{0,2}|RYZEN\\s?\\d\\s+\\d{4}[A-Z0-9]{0,4})", I);

    static Val setCpu(Ctx c) {
        String pair = c.pair("processor", "cpu", "ซีพียู");
        if (pair != null) return Val.of(pair);
        Matcher m = SET_CPU.matcher(c.name() + " | " + c.all());
        if (!m.find()) return Val.of(SpecHighlights.cpu(c.text()));
        String v = m.group(1).toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (v.matches("I[3579][- ].*")) v = "Intel Core " + v.replace(' ', '-').replaceFirst("^I", "i");
        else if (v.startsWith("ULTRA")) v = "Intel Core Ultra" + v.substring(5);
        else if (v.startsWith("RYZEN")) v = "AMD Ryzen" + v.substring(5).replaceFirst("^(\\d)", " $1");
        return Val.of(v);
    }

    static Val setGpu(Ctx c) {
        String s = c.name() + " | " + c.all();
        if (s.matches("(?is).*(NO VGA|ON ?BOARD|Integrated).*") && !GPU_CHIP.matcher(s).find()) return Val.of("การ์ดจอออนบอร์ด");
        Val chip = gpuChip(c);
        if (chip == null) return null;
        Matcher m = Pattern.compile("(?:RTX|GTX|RX)\\s?\\d{4}\\w*\\s+(\\d{1,2})\\s?GB", I).matcher(s);
        return Val.of(chip.text() + (m.find() ? " " + m.group(1) + "GB" : ""));
    }

    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,]*");

    /** DPI สูงสุดที่เขียนไว้ ("400-4000 dpi", "DPI : 1200 / 1600 / 2400", "Up to 4,800 DPI") */
    static Val dpi(Ctx c) {
        List<String> sources = new ArrayList<>();
        String pair = c.pair("dpi", "sensorresolution", "resolution", "ความละเอียด");
        if (pair != null) sources.add(pair);
        // สเปกแบบ "DPI : 1200 / 1600 / 2400" ถูกแยกเป็นหลายส่วน -> ดูทั้งข้อความรอบคำว่า DPI
        Matcher around = Pattern.compile("(?:DPI|CPI)\\s*[:：]?\\s*([\\d,\\s/\\-–]{3,40})|([\\d,\\s/\\-–]{3,40})\\s*(?:DPI|CPI)", I).matcher(c.all());
        while (around.find()) sources.add(around.group(1) != null ? around.group(1) : around.group(2));
        int max = 0;
        for (String s : sources) {
            Matcher n = NUMBER.matcher(s);
            while (n.find()) {
                int v = parseIntSafe(n.group().replace(",", ""));
                if (v >= 100 && v <= 100000 && v > max) max = v;
            }
        }
        return max == 0 ? null : Val.num(String.format(Locale.ROOT, "%,d DPI", max), (double) max);
    }

    /** การเชื่อมต่อแบบรวม: Bluetooth / Wireless 2.4GHz / มีสาย (ตามที่ข้อมูลเขียนไว้เท่านั้น) */
    static Val connection(Ctx c) {
        String pair = c.pair("connectivity", "connection", "การเชื่อมต่อ", "wirelesstechnology", "interface");
        String s = pair != null ? pair : c.all();
        List<String> out = new ArrayList<>();
        if (Pattern.compile("Bluetooth|บลูทูธ|\\bBT\\s?\\d", I).matcher(s).find()) out.add("Bluetooth");
        if (Pattern.compile("2\\.4\\s?G|HyperSpeed|Lightspeed", I).matcher(s).find()) {
            out.add("Wireless 2.4GHz");
        } else if (out.isEmpty() && Pattern.compile("Wireless|ไร้สาย|Dongle", I).matcher(s).find()) {
            // "ไร้สาย" เฉย ๆ ซ้ำกับ Bluetooth (หูฟังบลูทูธก็ชื่อ "หูฟังไร้สาย") -> ใส่เมื่อไม่รู้ชนิดเท่านั้น
            out.add("ไร้สาย");
        }
        if (Pattern.compile("\\bWired\\b|มีสาย|USB[\\s-]?(?:Cable|Wired)|3\\.5\\s?mm|\\bAUX\\b", I).matcher(s).find()) {
            out.add(Pattern.compile("3\\.5\\s?mm|\\bAUX\\b", I).matcher(s).find() ? "สาย 3.5mm" : "มีสาย");
        }
        if (out.isEmpty()) {
            // ชื่อสินค้าบอกประเภทไว้ (JIB: "WIRELESS MOUSE (เมาส์ไร้สาย)") ใช้ได้เมื่อสเปกไม่ได้เขียน
            if (Pattern.compile("Bluetooth|บลูทูธ", I).matcher(c.name()).find()) out.add("Bluetooth");
            else if (Pattern.compile("Wireless|ไร้สาย", I).matcher(c.name()).find()) out.add("ไร้สาย");
        }
        if (out.isEmpty()) return pair == null ? null : Val.of(pair);
        return Val.of(String.join(" / ", new LinkedHashSet<>(out)));
    }

    static Val buttons(Ctx c) {
        String pair = c.pair("numberofbuttons", "buttons", "จำนวนปุ่ม");
        Integer n = pair != null ? firstInt(Pattern.compile("(\\d{1,2})"), pair) : null;
        if (n == null) n = firstInt(Pattern.compile("(\\d{1,2})\\s?(?:programmable\\s+)?(?:Buttons?|ปุ่ม)", I), c.all());
        return n == null || n < 2 || n > 30 ? null : Val.num(n + " ปุ่ม", n.doubleValue());
    }

    static Val sensor(Ctx c) {
        // "Sensor Resolution : 4,800 DPI" คือ DPI ไม่ใช่ชื่อเซ็นเซอร์
        return c.pairs().stream()
                .filter(p -> (p.normKey().contains("sensor") || p.normKey().contains("เซ็นเซอร์")) && !p.normKey().contains("resolution"))
                .map(p -> Val.of(p.value()))
                .findFirst().orElse(null);
    }

    static Val polling(Ctx c) {
        String pair = c.pair("pollingrate", "polling", "reportrate");
        // "Up to 1,000Hz" มีจุลภาค
        Integer hz = pair != null ? maxInt(Pattern.compile("(\\d{1,2},\\d{3}|\\d{3,4})\\s?Hz", I), pair) : null;
        if (hz == null) hz = firstInt(Pattern.compile("Polling\\s*Rate[^\\d]{0,15}(?:up\\s*to\\s*)?(\\d{1,2},\\d{3}|\\d{3,4})\\s?Hz", I), c.all());
        return hz == null ? null : Val.num(String.format(Locale.ROOT, "%,d Hz", hz), hz.doubleValue());
    }

    static Val weightGram(Ctx c) {
        String pair = c.pair("weight", "น้ำหนัก");
        Matcher m = Pattern.compile("(\\d{2,4}(?:\\.\\d)?)\\s?(?:g|grams?|กรัม)\\b", I).matcher(pair != null ? pair : c.all());
        return m.find() ? Val.num(m.group(1) + " g", Double.parseDouble(m.group(1))) : null;
    }

    static Val keyboardLayout(Ctx c) {
        String s = c.all();
        Matcher pct = Pattern.compile("\\b(\\d{2,3})\\s?%", I).matcher(s);
        String size = null;
        if (pct.find()) {
            int p = Integer.parseInt(pct.group(1));
            if (p >= 40 && p <= 100) size = p + "%";
        }
        if (size == null && Pattern.compile("TKL|Tenkeyless", I).matcher(s).find()) size = "TKL";
        if (size == null && Pattern.compile("Full[\\s-]?Size", I).matcher(s).find()) size = "Full Size";
        String keys = SpecHighlights.keys(c.text());
        if (size == null && keys == null) return null;
        String text = size == null ? keys.replace("Keys", "ปุ่ม") : keys == null ? size : size + " (" + keys.replace("Keys", "ปุ่ม") + ")";
        return Val.of(text);
    }

    static Val keyboardSwitch(Ctx c) {
        String pair = c.pair("switch", "สวิตช์");
        if (pair != null) return Val.of(pair);
        Matcher m = Pattern.compile("([\\w-]+\\s(?:Red|Blue|Brown|Yellow|Silver|Black|White|Clear|Speed Silver)\\s?(?:Switch(?:es)?|Linear|Tactile|Clicky)?)\\b"
                + "|\\b(Optical|Membrane|Mechanical|Magnetic|Hall Effect)\\s?(?:Switch(?:es)?)?", I).matcher(c.all());
        if (!m.find()) return null;
        return Val.of((m.group(1) != null ? m.group(1) : m.group(2)).trim());
    }

    static Val lighting(Ctx c) {
        String pair = c.pair("lighting", "backlight", "ไฟ");
        if (pair != null) return Val.of(pair);
        Matcher m = Pattern.compile("\\b(RGB|Backlit|Backlight|White LED)\\b", I).matcher(c.all());
        return m.find() ? Val.of(m.group(1).toUpperCase(Locale.ROOT).equals("RGB") ? "RGB" : capitalize(m.group(1))) : null;
    }

    static Val driver(Ctx c) {
        String d = SpecHighlights.driver(c.text());
        return d == null ? null : Val.of(d.replace(" Driver", ""));
    }

    static Val batteryHours(Ctx c) {
        Integer h = maxInt(Pattern.compile("(\\d{1,3})\\s?(?:hours?|hrs?\\.?|ชั่วโมง|ชม\\.?)", I), c.all());
        return h == null || h > 500 ? null : Val.num(h + " ชั่วโมง", h.doubleValue());
    }

    static Val anc(Ctx c) {
        return Pattern.compile("\\bANC\\b|(?:Active|Hybrid|Adaptive)\\s+Noise\\s+Cancel|ตัดเสียงรบกวน(?!ของไมค์|ขณะสนทนา)", I).matcher(c.all()).find() ? Val.of("มี") : null;
    }

    static Val mic(Ctx c) {
        return Pattern.compile("Microphone|\\bMic\\b|ไมโครโฟน|ไมค์", I).matcher(c.all()).find() ? Val.of("มี") : null;
    }

    static Val speakerWatt(Ctx c) {
        String pair = c.pair("outputpower", "power", "กำลังขับ", "output");
        Matcher m = Pattern.compile("\\b(\\d{1,4}(?:\\.\\d)?)\\s?W(?:atts?)?\\b(?!i)", I).matcher(pair != null ? pair : c.all());
        return m.find() ? Val.num(m.group(1) + " W", Double.parseDouble(m.group(1))) : null;
    }

    static Val screenSize(Ctx c) {
        Matcher m = SCREEN.matcher(c.all());
        return m.find() ? Val.of(m.group(1) + " นิ้ว") : null;
    }

    static Val resolution(Ctx c) {
        Matcher m = Pattern.compile("\\b(\\d{3,4})\\s?[xX×]\\s?(\\d{3,4})\\b").matcher(c.all());
        return m.find() ? Val.of(m.group(1) + " x " + m.group(2)) : null;
    }

    static Val refresh(Ctx c) {
        Matcher m = Pattern.compile("\\b(\\d{2,3})\\s?Hz\\b", I).matcher(c.all());
        int best = 0;
        while (m.find()) {
            int hz = Integer.parseInt(m.group(1));
            if (hz >= 50 && hz <= 600 && hz > best) best = hz;
        }
        return best == 0 ? null : Val.num(best + " Hz", (double) best);
    }

    static Val panel(Ctx c) {
        Matcher m = Pattern.compile("\\b(QD-OLED|OLED|Mini[\\s-]?LED|Fast IPS|Nano IPS|IPS|VA|TN)\\b", I).matcher(c.all());
        return m.find() ? Val.of(m.group(1).toUpperCase(Locale.ROOT).replace("FAST IPS", "Fast IPS").replace("NANO IPS", "Nano IPS")) : null;
    }

    static Val responseMs(Ctx c) {
        Matcher m = Pattern.compile("(\\d(?:\\.\\d{1,2})?)\\s?ms\\b", I).matcher(c.all());
        double best = Double.MAX_VALUE;
        String text = null;
        while (m.find()) {
            double v = Double.parseDouble(m.group(1));
            if (v > 0 && v <= 30 && v < best) {
                best = v;
                text = m.group(1) + " ms";
            }
        }
        return text == null ? null : Val.num(text, best);
    }

    static Val printerFunctions(Ctx c) {
        String s = c.all();
        List<String> out = new ArrayList<>();
        if (Pattern.compile("\\bPrint|พิมพ์", I).matcher(s).find()) out.add("พิมพ์");
        if (Pattern.compile("\\bScan|สแกน", I).matcher(s).find()) out.add("สแกน");
        if (Pattern.compile("\\bCopy|ถ่ายเอกสาร|สำเนา", I).matcher(s).find()) out.add("ถ่ายเอกสาร");
        if (Pattern.compile("\\bFax|แฟกซ์", I).matcher(s).find()) out.add("แฟกซ์");
        return out.size() < 2 ? null : Val.of(String.join(" / ", out));
    }

    static Val ppm(Ctx c) {
        Integer v = maxInt(Pattern.compile("(\\d{1,3}(?:\\.\\d)?)\\s?(?:ppm|ipm|แผ่น\\s?/\\s?นาที|หน้า\\s?/\\s?นาที)", I), c.all());
        return v == null ? null : Val.num(v + " แผ่น/นาที", v.doubleValue());
    }

    static Val wifi(Ctx c) {
        return Pattern.compile("Wi-?Fi|Wireless LAN", I).matcher(c.all()).find() ? Val.of("มี") : null;
    }

    static Val thickness(Ctx c) {
        String pair = c.pair("thickness", "ความหนา");
        Matcher m = Pattern.compile("(\\d(?:\\.\\d)?)\\s?mm", I).matcher(pair != null ? pair : "");
        if (m.find()) return Val.of(m.group(1) + " mm");
        m = Pattern.compile("[xX]\\s?(\\d(?:\\.\\d)?)\\s?mm\\b", I).matcher(c.all());
        return m.find() ? Val.of(m.group(1) + " mm") : null;
    }

    private static final Pattern WARRANTY_YEARS = Pattern.compile(
            "(?:Warranty|รับประกัน)\\s*(?:[:：]\\s*)?(?:\\D{0,12}?)(\\d{1,2})\\s*(?:Years?|ปี)|(?:^|\\|)\\s*(\\d{1,2})\\s*Years?\\s*(?:Warranty\\s*)?(?:\\||$)"
                    + "|(\\d{1,2})\\s*(?:Years?|ปี)\\b[^|/•]{0,30}Warranty", I);

    static Val warranty(Ctx c) {
        Matcher m = WARRANTY_YEARS.matcher(c.spec);
        if (!m.find()) return null;
        String y = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
        int years = Integer.parseInt(y);
        return years < 1 || years > 10 ? null : Val.num(years + " ปี", (double) years);
    }

    // ===================== ช่วย =====================

    private static Val capacityVal(String amount, String unit) {
        double v = Double.parseDouble(amount);
        boolean tb = unit.equalsIgnoreCase("TB");
        String text = (amount.endsWith(".0") ? amount.substring(0, amount.length() - 2) : amount) + (tb ? " TB" : " GB");
        return Val.num(text, tb ? v * 1000 : v);
    }

    private static Integer firstInt(Pattern p, String s) {
        if (s == null) return null;
        Matcher m = p.matcher(s);
        while (m.find()) {
            for (int g = 1; g <= m.groupCount(); g++) {
                if (m.group(g) != null && m.group(g).matches("[\\d,]+")) return parseIntSafe(m.group(g).replace(",", ""));
            }
        }
        return null;
    }

    private static Integer maxInt(Pattern p, String s) {
        Matcher m = p.matcher(s);
        Integer best = null;
        while (m.find()) {
            String g = m.group(1).replace(",", "");
            int v = (int) Math.round(Double.parseDouble(g));
            if (best == null || v > best) best = v;
        }
        return best;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String norm(String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[\\s._\\-/()]+", "");
    }

    private static String clip(String s) {
        if (s == null) return null;
        String v = s.trim().replaceAll("\\s+", " ");
        if (v.isEmpty()) return null;
        return v.length() <= MAX_VALUE ? v : v.substring(0, MAX_VALUE - 1).trim() + "…";
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase(Locale.ROOT);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
