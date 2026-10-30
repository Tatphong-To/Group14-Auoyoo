package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.llm.SpecQuery;
import com.itproject.backend.llm.SpecQuery.Constraint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * กรองสินค้าด้วยเงื่อนไขสเปค (SpecQuery) โดยใช้ค่าที่ SpecFields อ่านได้จากสเปคของสินค้าแต่ละชิ้น — ไม่ใช้ AI
 *  - สินค้าที่มีหัวข้อนั้นแต่อ่านค่าไม่ได้ = ไม่ผ่าน (นับไว้แจ้งผู้ใช้) เพราะยืนยันไม่ได้ว่าตรงเงื่อนไข
 *  - สินค้าคนละชนิดที่ไม่มีหัวข้อนั้นเลย (ค้นความจุแรมในหมวดชิ้นส่วนแล้วเจอการ์ดจอ) = ไม่ผ่าน ไม่นับว่าอ่านไม่ได้
 *  - หัวข้อที่ทั้งชุดสินค้าไม่มีชิ้นไหนอ่านค่าได้เลย (ขอขนาดจอในหมวดเมาส์) = ยังกรองหัวข้อนั้นไม่ได้ -> ไม่ใช้กรอง แจ้งผู้ใช้แทน
 */
public final class SpecFilter {

    /**
     * @param matched     สินค้าที่ผ่านทุกเงื่อนไข (ลำดับเดิม)
     * @param applied     เงื่อนไขที่ใช้กรองจริง
     * @param unsupported เงื่อนไขที่หมวดนี้ยังอ่านค่าไม่ได้เลย (ไม่ได้ใช้กรอง)
     * @param unreadable  จำนวนสินค้าที่ถูกตัดเพราะอ่านค่าของเงื่อนไขที่ใช้กรองไม่ได้
     */
    public record Outcome(List<ProductResponse> matched, List<Constraint> applied, List<Constraint> unsupported, int unreadable) {
    }

    /**
     * หัวข้อของเงื่อนไข -> หัวข้อใน SpecFields ที่ใช้ดูค่า (ตามลำดับ ใช้ตัวแรกที่สินค้ามี)
     * "หัวข้อ@ชนิด" = ใช้เฉพาะสินค้าชนิดนั้น (capacity ของแรมกับของไดรฟ์เป็นคนละความหมาย)
     */
    static final Map<String, List<String>> FIELD_KEYS = Map.ofEntries(
            Map.entry("ram", List.of("ram", "capacity@" + SpecFields.RAM)),
            Map.entry("ssd", List.of("ssd", "capacity@" + SpecFields.STORAGE)),
            Map.entry("vram", List.of("vram", "gpu", "gpuChip")),
            Map.entry("weight", List.of("weight")),
            Map.entry("screenInch", List.of("size", "screen")),
            Map.entry("refresh", List.of("refresh", "screen")),
            Map.entry("response", List.of("response")),
            Map.entry("dpi", List.of("dpi", "printDpi")),
            Map.entry("buttons", List.of("buttons")),
            Map.entry("battery", List.of("battery")),
            Map.entry("watt", List.of("watt")),
            Map.entry("speed", List.of("speed")),
            Map.entry("thickness", List.of("thickness")),
            Map.entry("driver", List.of("driver")),
            Map.entry("read", List.of("read")),
            Map.entry("warranty", List.of("warranty")),
            Map.entry("polling", List.of("polling")),
            Map.entry("boost", List.of("boost")),
            Map.entry("cores", List.of("cores")),
            Map.entry("clock", List.of("clock")),
            Map.entry("cache", List.of("cache")),
            Map.entry("bus", List.of("bus")),
            Map.entry("m2", List.of("m2")),
            Map.entry("latency", List.of("latency")),
            Map.entry("ipx", List.of("ipx")),
            Map.entry("ipxAny", List.of("ipx")),
            Map.entry("cpu", List.of("cpu")),
            Map.entry("gpu", List.of("gpu", "gpuChip")),
            Map.entry("resolution", List.of("resolution", "screen")),
            Map.entry("panel", List.of("panel", "screen")),
            Map.entry("os", List.of("os")),
            Map.entry("layout", List.of("layout")),
            Map.entry("switch", List.of("switch")),
            Map.entry("lighting", List.of("lighting")),
            Map.entry("connection", List.of("connection")),
            Map.entry("type", List.of("type")),
            Map.entry("printerType", List.of("printerType")),
            Map.entry("functions", List.of("functions")),
            Map.entry("wifi", List.of("wifi")),
            Map.entry("surface", List.of("surface")),
            Map.entry("port", List.of("port", "ports")),
            Map.entry("chipset", List.of("chipset")),
            Map.entry("socket", List.of("socket")),
            Map.entry("ramType", List.of("ramType", "ram")),
            Map.entry("vramType", List.of("vramType", "gpu")),
            Map.entry("driveType", List.of("driveType", "ssd")),
            Map.entry("efficiency", List.of("efficiency")),
            Map.entry("modular", List.of("modular")),
            Map.entry("form", List.of("form")),
            Map.entry("sensor", List.of("sensor")));

    /** หัวข้อที่ SpecFields เก็บเป็นข้อความ (ไม่มีตัวเลข) -> ดึงตัวเลขออกจากข้อความ */
    private static final Map<String, Pattern> NUMBER_IN_TEXT = Map.of(
            "screenInch", Pattern.compile("(\\d{2}(?:\\.\\d)?)\\s?(?:นิ้ว|inch|\"|”)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            "refresh", Pattern.compile("(\\d{2,3})\\s?hz", Pattern.CASE_INSENSITIVE),
            "vram", Pattern.compile("(\\d{1,2})\\s?gb", Pattern.CASE_INSENSITIVE),
            "thickness", Pattern.compile("(\\d+(?:\\.\\d+)?)\\s?mm", Pattern.CASE_INSENSITIVE),
            "driver", Pattern.compile("(\\d+(?:\\.\\d+)?)\\s?mm", Pattern.CASE_INSENSITIVE),
            "ipx", Pattern.compile("ip(?:x|\\d)?(\\d)", Pattern.CASE_INSENSITIVE),
            "dpi", Pattern.compile("(\\d{3,5})", Pattern.CASE_INSENSITIVE));

    private SpecFilter() {
    }

    public static Outcome apply(List<ProductResponse> products, List<Constraint> constraints) {
        if (constraints == null || constraints.isEmpty()) {
            return new Outcome(products, List.of(), List.of(), 0);
        }
        Map<Constraint, Pattern> patterns = new HashMap<>();
        for (Constraint c : constraints) {
            if (c.op() == SpecQuery.Op.HAS) {
                patterns.put(c, Pattern.compile(c.valuePattern(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
            }
        }
        // อ่านสเปคครั้งเดียวต่อสินค้า
        List<SpecFields.Result> specs = new ArrayList<>(products.size());
        for (ProductResponse p : products) {
            specs.add(SpecFields.of(p.getCategory(), p.getProductName(), p.getSpecification()));
        }
        List<Constraint> applied = new ArrayList<>();
        List<Constraint> unsupported = new ArrayList<>();
        for (Constraint c : constraints) {
            boolean anyReadable = specs.stream().anyMatch(r -> valueOf(r, c) != null);
            (anyReadable ? applied : unsupported).add(c);
        }
        List<ProductResponse> matched = new ArrayList<>();
        int unreadable = 0;
        for (int i = 0; i < products.size(); i++) {
            SpecFields.Result r = specs.get(i);
            boolean ok = true;
            boolean missing = false;
            for (Constraint c : applied) {
                if (!hasField(r, c)) {
                    ok = false; // สินค้าคนละชนิด ไม่มีหัวข้อนี้
                    break;
                }
                Value v = valueOf(r, c);
                if (v == null) {
                    missing = true;
                    ok = false;
                    break;
                }
                if (!satisfies(v, c, patterns.get(c))) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                matched.add(products.get(i));
            } else if (missing) {
                unreadable++;
            }
        }
        return new Outcome(matched, List.copyOf(applied), List.copyOf(unsupported), unreadable);
    }

    /** ค่าของสินค้าสำหรับเงื่อนไข: ข้อความ + ตัวเลข (เงื่อนไขตัวเลขแต่อ่านตัวเลขไม่ได้ = null) */
    record Value(String text, Double number) {
    }

    /** สินค้าชิ้นนี้มีหัวข้อของเงื่อนไขไหม (ไม่สนว่าอ่านค่าได้หรือไม่) */
    static boolean hasField(SpecFields.Result r, Constraint c) {
        for (String key : FIELD_KEYS.getOrDefault(c.key(), List.of(c.key()))) {
            if (field(r, key, false) != null) {
                return true;
            }
        }
        return false;
    }

    static Value valueOf(SpecFields.Result r, Constraint c) {
        for (String key : FIELD_KEYS.getOrDefault(c.key(), List.of(c.key()))) {
            SpecFields.Field f = field(r, key, true);
            if (f == null) {
                continue;
            }
            if (c.op() == SpecQuery.Op.HAS) {
                return new Value(f.value().toLowerCase(Locale.ROOT), null);
            }
            Double n = numberOf(c.key(), f, r.kind());
            if (n != null) {
                return new Value(f.value(), n);
            }
        }
        return null;
    }

    /** หัวข้อ key ของสินค้า ("หัวข้อ@ชนิด" = เฉพาะชนิดนั้น); withValue = ต้องมีค่า */
    private static SpecFields.Field field(SpecFields.Result r, String key, boolean withValue) {
        String name = key;
        int at = key.indexOf('@');
        if (at >= 0) {
            if (!key.substring(at + 1).equals(r.kind())) {
                return null;
            }
            name = key.substring(0, at);
        }
        for (SpecFields.Field f : r.fields()) {
            if (f.key().equals(name) && (!withValue || f.value() != null)) {
                return f;
            }
        }
        return null;
    }

    private static Double numberOf(String constraintKey, SpecFields.Field f, String kind) {
        Double n = f.number();
        Pattern inText = NUMBER_IN_TEXT.get(constraintKey);
        if (n == null && inText != null) {
            // หัวข้อที่เก็บเป็นข้อความ: จอโน้ตบุ๊ค "16 นิ้ว 144Hz", การ์ดจอ "RTX 4060 8GB", "IPX7", "4800x1200 dpi"
            Matcher m = inText.matcher(f.value());
            n = m.find() ? Double.parseDouble(m.group(1)) : null;
        }
        if (n != null && constraintKey.equals("weight") && "Notebook".equals(kind)) {
            n = n * 1000; // SpecFields เก็บน้ำหนักโน้ตบุ๊คเป็น kg เงื่อนไขเป็นกรัม
        }
        return n;
    }

    private static boolean satisfies(Value v, Constraint c, Pattern pattern) {
        if (c.op() == SpecQuery.Op.HAS) {
            return pattern.matcher(v.text()).find();
        }
        double x = v.number();
        double target = c.number();
        return switch (c.op()) {
            case GT -> x > target + 1e-9;
            case GE -> x >= target - 1e-9;
            case LT -> x < target - 1e-9;
            case LE -> x <= target + 1e-9;
            case EQ -> Math.abs(x - target) <= Math.max(c.tolerance(), 1e-9);
            case HAS -> false;
        };
    }
}
