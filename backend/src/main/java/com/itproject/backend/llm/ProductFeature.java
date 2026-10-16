package com.itproject.backend.llm;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.service.SpecFields;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * พจนานุกรมคุณสมบัติที่ผู้ใช้ขอได้ในแชท AI แนะนำ ("หูฟังเกมมิ่ง", "เมาส์ไร้สายเงียบ") — ใช้จัดอันดับสินค้า ไม่ใช่ตัวกรอง
 *  - queryTerms: คำในคำถามที่แปลว่าต้องการคุณสมบัตินี้ (RecommendationQueryParser — ภาษาอังกฤษเทียบทั้งคำ)
 *  - match(): สินค้าตรงคุณสมบัตินี้แค่ไหน จากชื่อ + สเปกใน DB เท่านั้น
 *      1.0 = เจอในชื่อสินค้าหรือหัวข้อสเปก, 0.6 = เจอแค่ในคำบรรยายยาว ๆ ของร้าน, 0 = ไม่เจอ/ไม่มีข้อมูล
 * key (ชื่อ enum) คือค่าที่ AI สำรองต้องเลือกจากรายการนี้เท่านั้น และเป็นค่าที่เก็บใน context ของแชท
 */
public enum ProductFeature {

    GAMING("เกมมิ่ง", "สำหรับเล่นเกม/เกมเมอร์",
            List.of("เกมมิ่ง", "เกมมิ้ง", "gaming", "gamer", "เกมเมอร์", "เล่นเกม", "สายเกม", "esport", "esports"),
            "\\b(gaming|gamer|e-?sports?)\\b|เกมมิ่ง|เกมมิ้ง|เกมเมอร์|สำหรับเล่นเกม|เล่นเกม"),
    WIRELESS("ไร้สาย", "เชื่อมต่อแบบไร้สาย (Wireless 2.4GHz หรือ Bluetooth)",
            List.of("ไร้สาย", "wireless", "ไม่มีสาย"), null),
    BLUETOOTH("บลูทูธ", "เชื่อมต่อด้วย Bluetooth",
            List.of("บลูทูธ", "bluetooth"), null),
    NOISE_CANCELLING("ตัดเสียงรบกวน", "ตัดเสียงรบกวนรอบข้าง (ANC) ไม่ใช่แค่ไมค์ตัดเสียง",
            List.of("ตัดเสียงรบกวน", "ตัดเสียง", "noise cancelling", "noise canceling", "anc"),
            "\\bANC\\b|(active|hybrid|adaptive)\\s+noise\\s+cancel|(?<!ไมค์)(?<!ไมโครโฟน)(?<!ไมค์ )ตัดเสียงรบกวน(?!ของไมค์|ขณะสนทนา|ขณะคุย)"),
    SILENT("เงียบ", "เสียงคลิก/เสียงกดเงียบ",
            List.of("เงียบ", "เสียงเบา", "ไร้เสียง", "silent", "quiet"),
            "\\b(silent|quiet|noiseless)\\b|เงียบ|ไร้เสียง|เสียงคลิกเบา"),
    MECHANICAL("แมคคานิคอล", "คีย์บอร์ดแบบแมคคานิคอล (มีสวิตช์)",
            List.of("แมคคานิคอล", "แมคคานิค", "แมกคานิคอล", "mechanical"),
            "\\bmechanical\\b|แมคคานิคอล|แมคคานิค|\\b(red|blue|brown|yellow|silver|black|white|clear|pink|crystal)\\s+switch|hot-?swap|gateron|kailh|outemu|cherry\\s+mx"),
    RGB("ไฟ RGB", "มีไฟ RGB",
            List.of("rgb", "ไฟrgb", "มีไฟ", "ไฟสวย"),
            "\\bRGB\\b"),
    MICROPHONE("มีไมโครโฟน", "มีไมโครโฟนในตัว (คุยงาน/ประชุม/เล่นเกม)",
            List.of("ไมค์", "ไมโครโฟน", "mic", "microphone", "คุยโทรศัพท์"),
            "\\b(mic|microphone)\\b|ไมค์|ไมโครโฟน"),
    LIGHTWEIGHT("น้ำหนักเบา", "น้ำหนักเบา พกพาง่าย",
            List.of("น้ำหนักเบา", "ตัวเบา", "เครื่องเบา", "พกพาง่าย", "พกพาสะดวก", "พกง่าย", "lightweight"),
            "\\b(lightweight|ultra-?light|ultralight)\\b|น้ำหนักเบา|เบาพิเศษ"),
    OFFICE("ใช้ทำงาน", "ใช้ทำงานออฟฟิศ/เอกสาร/ประชุมออนไลน์",
            List.of("ทำงาน", "งานออฟฟิศ", "ออฟฟิศ", "office", "งานเอกสาร", "ประชุมออนไลน์", "เรียนออนไลน์", "work"),
            null);

    /** น้ำหนักที่ถือว่า "เบา" เมื่อสเปกมีตัวเลข */
    private static final double LIGHT_MOUSE_GRAMS = 70;
    private static final double LIGHT_NOTEBOOK_KG = 1.5;
    private static final double GAMING_REFRESH_HZ = 144;

    private static final int I = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern OFFICE_NOTEBOOK = Pattern.compile("\\boffice\\b|\\bms\\s?365\\b|microsoft\\s?365", I);
    private static final Pattern OFFICE_INPUT = Pattern.compile("\\b(office|ergonomic|ergo|silent|quiet)\\b|ออฟฟิศ|เพื่อสุขภาพ|เงียบ", I);
    private static final Pattern OFFICE_MONITOR = Pattern.compile("eye\\s?care|flicker[\\s-]?free|low\\s?blue\\s?light|ถนอมสายตา", I);
    private static final Pattern OFFICE_PRINTER = Pattern.compile("\\b(wi-?fi|duplex|adf)\\b|all[\\s-]?in[\\s-]?one|พิมพ์\\s?2\\s?หน้า", I);
    private static final Pattern WIRELESS_NAME = Pattern.compile("\\b(wireless|bluetooth|true\\s+wireless|tws)\\b|ไร้สาย|บลูทูธ", I);
    private static final Pattern BLUETOOTH_TEXT = Pattern.compile("\\bbluetooth\\b|บลูทูธ|\\bBT\\s?\\d\\.\\d", I);

    private final String label;
    private final String description;
    private final List<String> queryTerms;
    private final Pattern pattern;

    ProductFeature(String label, String description, List<String> queryTerms, String regex) {
        this.label = label;
        this.description = description;
        this.queryTerms = queryTerms;
        this.pattern = regex == null ? null : Pattern.compile(regex, I);
    }

    /** ชื่อที่แสดงให้ผู้ใช้เห็น เช่น "เกมมิ่ง" */
    public String label() {
        return label;
    }

    /** คำอธิบายสั้น ๆ สำหรับ AI สำรองที่เลือกคุณสมบัติจากคำถาม */
    public String description() {
        return description;
    }

    public List<String> queryTerms() {
        return queryTerms;
    }

    public static Optional<ProductFeature> fromKey(String key) {
        if (key == null) {
            return Optional.empty();
        }
        String k = key.trim().toUpperCase(Locale.ROOT);
        for (ProductFeature f : values()) {
            if (f.name().equals(k)) {
                return Optional.of(f);
            }
        }
        return Optional.empty();
    }

    /** สินค้าตรงคุณสมบัตินี้แค่ไหน (0 / 0.6 / 1.0) จากข้อมูลใน DB เท่านั้น */
    public double match(ProductResponse p) {
        String name = nz(p.getProductName());
        String spec = nz(p.getSpecification());
        String category = nz(p.getCategory());
        return switch (this) {
            case WIRELESS -> {
                String conn = SpecFields.connectionOf(name, spec);
                boolean wireless = conn != null && conn.matches("(?s).*(Bluetooth|2\\.4GHz|ไร้สาย).*");
                yield wireless || WIRELESS_NAME.matcher(name).find() ? 1.0 : 0;
            }
            case BLUETOOTH -> {
                String conn = SpecFields.connectionOf(name, spec);
                yield (conn != null && conn.contains("Bluetooth")) || BLUETOOTH_TEXT.matcher(name).find() ? 1.0
                        : BLUETOOTH_TEXT.matcher(spec).find() ? 0.6 : 0;
            }
            case GAMING -> {
                if (category.equals("Monitor")) {
                    Double hz = SpecFields.numberOf(category, name, spec, "refresh");
                    if (hz != null && hz >= GAMING_REFRESH_HZ) {
                        yield 1.0;
                    }
                }
                yield byPattern(pattern, name, spec);
            }
            case LIGHTWEIGHT -> {
                Double weight = SpecFields.numberOf(category, name, spec, "weight");
                boolean light = weight != null && (category.equals("Notebook") ? weight <= LIGHT_NOTEBOOK_KG
                        : category.equals("Mouse") && weight <= LIGHT_MOUSE_GRAMS);
                yield light ? 1.0 : byPattern(pattern, name, spec);
            }
            case OFFICE -> switch (category) {
                case "Notebook", "Computer Set", "Computer / PC" -> byPattern(OFFICE_NOTEBOOK, name, spec);
                case "Mouse", "Keyboard", "Mouse Pad" -> byPattern(OFFICE_INPUT, name, spec);
                case "Headphone", "Speaker" -> MICROPHONE.match(p);
                case "Monitor" -> byPattern(OFFICE_MONITOR, name, spec);
                case "Printer" -> byPattern(OFFICE_PRINTER, name, spec);
                default -> byPattern(OFFICE_NOTEBOOK, name, spec);
            };
            default -> byPattern(pattern, name, spec);
        };
    }

    /** ชื่อหรือหัวข้อสเปก = 1.0, เจอแค่ในคำบรรยายยาว ๆ = 0.6 */
    private static double byPattern(Pattern p, String name, String spec) {
        if (p.matcher(name).find() || p.matcher(SpecFields.structuredText(spec)).find()) {
            return 1.0;
        }
        return p.matcher(spec).find() ? 0.6 : 0;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
