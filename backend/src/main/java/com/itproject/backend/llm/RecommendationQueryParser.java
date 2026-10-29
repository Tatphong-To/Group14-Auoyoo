package com.itproject.backend.llm;

import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.service.CategoryPriceRangeCache;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ตัวแยกเงื่อนไขจากข้อความอิสระของผู้ใช้ — เป็น rule-based ล้วน ๆ ไม่ใช้ LLM
 * เพื่อป้องกันไม่ให้ LLM เป็นคนตัดสินใจว่าจะกรองสินค้าอย่างไร
 */
@Component
public class RecommendationQueryParser {

    // ตัดไม้ไต่คู้ (็) วรรณยุกต์ (่ ้ ๊ ๋) และการันต์ (์) ก่อนเทียบชื่อหมวด
    // กันปัญหาสะกดต่างกัน เช่น "โน๊ตบุ๊ค" vs "โน้ตบุ๊ค", "แล็ปท็อป" vs "แลปทอป", "เมาส์" vs "เมาส"
    private static final Pattern THAI_SPELLING_MARKS = Pattern.compile("[็-์]");

    // คำภาษาอังกฤษต้องเป็นทั้งคำ ("under" ไม่ไปตรงกับ "thunder") — ข้อความถูกแปลงเป็นตัวพิมพ์เล็กก่อนแล้ว
    private static String englishWords(String alternatives) {
        return "(?<![a-z])(?:" + alternatives + ")(?![a-z])";
    }

    // "20k", "2 หมื่น", "1.5 พัน", "1-2 หมื่น" -> ขยายเป็นตัวเลขเต็มก่อนเข้า regex ราคา ไม่งั้น "งบ 2 หมื่น" ถูกอ่านเป็นงบ 2 บาท
    private static final String AMOUNT_UNIT = "(k(?![a-z])|พัน|หมื่น|แสน)";
    private static final Pattern AMOUNT_UNIT_RANGE_PATTERN =
            Pattern.compile("(?<![\\w.])(\\d+(?:\\.\\d+)?)\\s*(-|ถึง|to)\\s*(\\d+(?:\\.\\d+)?)\\s*" + AMOUNT_UNIT);
    private static final Pattern AMOUNT_UNIT_PATTERN =
            Pattern.compile("(?<![\\w.])(\\d+(?:\\.\\d+)?)\\s*" + AMOUNT_UNIT);
    private static final Map<String, BigDecimal> UNIT_MULTIPLIERS = Map.of(
            "k", new BigDecimal("1000"), "พัน", new BigDecimal("1000"),
            "หมื่น", new BigDecimal("10000"), "แสน", new BigDecimal("100000"));

    private static final String BAHT = "(?:บาท|" + englishWords("baht|thb|bath") + ")"; // "bath" = สะกดผิดที่พบบ่อย

    // เอาไว้จับตัวเลขงบประมาณสูงสุด เช่น "งบ 20000", "งบไม่เกิน 20,000", "ราคาไม่เกิน 20000", "20000 บาท", "ไม่เกิน 30000",
    // "budget 1000", "under 20000", "below 5000", "less than 800", "500 baht"
    private static final Pattern BUDGET_KEYWORD_PATTERN = Pattern.compile(
            "(?:งบไม่เกิน|งบ|ราคาไม่เกิน|ไม่เกิน|" + englishWords("budget|under|below|less than|max|maximum") + ")"
            + "\\s*[:\\-]?\\s*([\\d,]+)");
    private static final Pattern BUDGET_SUFFIX_PATTERN =
            Pattern.compile("([\\d,]+)\\s*" + BAHT);

    // ช่วงราคา เช่น "งบ 10000-20000", "ระหว่าง 10000 ถึง 20000", "10000-20000 บาท", "between 1000 and 2000", "1000 to 2000 baht"
    // ต้องมีคำนำหน้า (งบ/ราคา/ระหว่าง/budget/between/price/from) หรือ "บาท/baht" ต่อท้าย — ตัวเลข-ขีด-ตัวเลขลอย ๆ ไม่ใช่ราคา
    // ("จอ 24-27 นิ้ว", "i5-12400", "rtx 3060-4060" เคยถูกอ่านเป็นงบ)
    private static final String RANGE_CONNECTOR = "(?:-|ถึง|" + englishWords("to|and") + ")";
    private static final Pattern PRICE_RANGE_PATTERN = Pattern.compile(
            "(?:งบ|ราคา|ระหว่าง|" + englishWords("budget|between|price|from") + ")"
            + "\\s*([\\d,]+)\\s*" + RANGE_CONNECTOR + "\\s*([\\d,]+)"
            + "|(?<![\\w.,])([\\d,]+)\\s*" + RANGE_CONNECTOR + "\\s*([\\d,]+)\\s*" + BAHT);

    // งบขั้นต่ำ เช่น "ตั้งแต่ 15000", "อย่างน้อย 15000", "ขั้นต่ำ 15000", "at least 15000", "over 15000", "above 15000"
    private static final Pattern MIN_PRICE_PATTERN = Pattern.compile(
            "(?:ตั้งแต่|อย่างน้อย|ขั้นต่ำ|" + englishWords("at least|over|above|more than|minimum") + ")"
            + "\\s*[:\\-]?\\s*([\\d,]+)");

    // จำนวนสินค้าที่ขอ เช่น "ขอ 3 ชิ้น", "3-5 อัน", "อันเดียว", "3 pieces", "5 items" — ต้องจับและตัดออกก่อนเข้า regex ราคา
    // ไม่งั้น "3-5 ชิ้น" กลายเป็นงบ 3-5 บาท
    // ตัวเลขต้องไม่ต่อจากตัวอักษร/ตัวเลขอื่น และยาวไม่เกิน 3 หลัก — "RTX 4060 ตัวไหนดี", "i7 ตัวไหน" จึงไม่ถูกนับเป็นจำนวน
    private static final String COUNT_UNIT = "(?:ชิ้น|อัน|รายการ|ตัว|เครื่อง|รุ่น|" + englishWords("pieces?|pcs|items?|units?") + ")";
    private static final Pattern QUANTITY_RANGE_PATTERN =
            Pattern.compile("(?<![\\w.,])(\\d{1,3})\\s*(?:-|ถึง|to)\\s*(\\d{1,3})\\s*" + COUNT_UNIT);
    private static final Pattern QUANTITY_PATTERN =
            Pattern.compile("(?<![\\w.,])(\\d{1,3})\\s*" + COUNT_UNIT);
    private static final Pattern QUANTITY_ONE_PATTERN =
            Pattern.compile(COUNT_UNIT + "\\s*เดียว");
    public static final int MIN_QUANTITY = 1;
    public static final int MAX_QUANTITY = 10; // เพดานกัน prompt ที่ส่งให้ LLM ยาวเกินไป

    /**
     * คำบอกระดับราคาเชิงคุณภาพ -> แปลเป็นช่วงราคาตาม percentile ของหมวดนั้น (ดู CategoryPriceRangeCache)
     * ใส่เฉพาะคำที่บอกระดับราคาชัดเจน — คำบอกกลุ่มผู้ใช้ที่งบไม่แน่นอน เช่น "โปรแกรมเมอร์" ไม่ใส่ ไม่เดาให้
     * "ท็อป" เดี่ยว ๆ ไม่ใส่ เพราะอยู่ในคำว่า "แล็ปท็อป"/"เดสก์ท็อป" ใช้เฉพาะวลีที่ชัดว่าหมายถึงระดับสูงสุด
     */
    private static final List<String> BUDGET_TERMS =
            List.of("นักศึกษา", "ประหยัด", "มือใหม่", "ราคาถูก", "ราคาไม่แพง", "ถูกๆ", "ถูก ๆ",
                    "student", "cheap", "budget", "affordable");
    private static final List<String> PREMIUM_TERMS = List.of("พรีเมียม", "หรู", "เรือธง", "รุ่นท็อป", "ตัวท็อป", "ระดับท็อป", "ท็อปสุด",
            "premium", "flagship", "high-end", "high end");
    // วลีที่มีคำข้างบนอยู่แต่ไม่ได้พูดถึงราคา (เช่น ปริ้นเตอร์ "ประหยัดหมึก") — ตัดทิ้งก่อนหาคำบอกระดับราคา
    private static final List<String> NON_PRICE_PHRASES =
            List.of("ประหยัดไฟ", "ประหยัดหมึก", "ประหยัดพลังงาน", "ประหยัดพื้นที่", "ประหยัดแบต");

    public enum PriceTier { BUDGET, PREMIUM, NONE }

    /**
     * ลักษณะการใช้งาน/อาชีพที่ผู้ใช้บอกมา -> ใช้จัดลำดับสินค้าตามสเปก (RecommendationService) ไม่เกี่ยวกับระดับราคา
     * "ราคาโปรแกรมเมอร์" จึงได้ persona แต่ priceTier ยังเป็น NONE (ไม่รู้ว่างบเท่าไร ไม่เดา)
     * จับได้ไม่ได้แปลว่าจัดลำดับได้ — ตอนนี้มีเกณฑ์จริงแค่ PROGRAMMER/VIDEO_EDITOR ในหมวดที่มีสเปก RAM/GPU
     */
    public enum Persona { OFFICE_WORKER, PROGRAMMER, VIDEO_EDITOR, INFLUENCER, NONE }

    /**
     * คำที่ใช้จับแต่ละ persona (เรียงตาม enum) — คำภาษาอังกฤษเทียบทั้งคำ, ภาษาไทยเทียบแบบ substring หลัง normalize
     * ตั้งใจไม่ใส่คำเดี่ยวที่กำกวม: "office" (ผู้ใช้มักหมายถึง MS Office), "ทำงาน" ("ทำงานได้ดีไหม"), "ไลฟ์" ("ไลฟ์สไตล์"),
     * "dev", "editor" ("text editor", "code editor"), "creator"
     */
    private static final List<Map.Entry<Persona, List<String>>> PERSONA_TERMS = List.of(
            Map.entry(Persona.OFFICE_WORKER, List.of("คนทำงาน", "วัยทำงาน", "พนักงานออฟฟิศ", "ทำงานออฟฟิศ", "งานออฟฟิศ",
                    "งานเอกสาร", "ประชุมออนไลน์", "office worker")),
            Map.entry(Persona.PROGRAMMER, List.of("โปรแกรมเมอร์", "เขียนโปรแกรม", "programmer", "เขียนโค้ด", "coding",
                    "developer", "software engineer")),
            Map.entry(Persona.VIDEO_EDITOR, List.of("นักตัดต่อ", "ตัดต่อวิดีโอ", "ตัดต่อวีดีโอ", "ตัดต่อคลิป",
                    "video editor", "video editing")),
            Map.entry(Persona.INFLUENCER, List.of("influencer", "อินฟลูเอนเซอร์", "content creator", "ครีเอเตอร์",
                    "ทำคอนเทนต์", "สายคอนเทนต์", "ไลฟ์สตรีม", "สตรีมเมอร์", "streamer", "youtuber", "ยูทูบเบอร์")));
    // วลีที่มีคำข้างบนอยู่แต่ไม่ได้บอก persona ("คนทำงานบ้าน" = แม่บ้าน ไม่ใช่คนทำงานออฟฟิศ) — ตัดทิ้งก่อนหา persona
    // "ทำงานที่บ้าน" ไม่ถูกตัด ("งานที่บ้าน" ไม่ใช่ "งานบ้าน") — "คนทำงานที่บ้าน" ยังเป็นคนทำงาน
    private static final List<String> NON_PERSONA_PHRASES = List.of("งานบ้าน");

    /**
     * คุณสมบัติที่ผู้ใช้ขอได้ แต่ระบบยังไม่มีข้อมูล/กฎให้จัดอันดับ (key = ป้ายที่แสดงให้ผู้ใช้เห็น) — ใช้แจ้งผู้ใช้ตรง ๆ
     * "สเปคดี" ไม่มีเกณฑ์นิยามไว้ (persona จัดลำดับได้แค่ RAM/GPU ในบางหมวด) จึงห้ามตีความเป็นการจัดอันดับ
     * (ไร้สาย/บลูทูธ/ตัดเสียงรบกวน ย้ายไปเป็นคุณสมบัติที่จัดอันดับได้แล้ว — ดู ProductFeature)
     */
    private static final List<Map.Entry<String, List<String>>> UNSUPPORTED_FEATURE_TERMS = List.of(
            Map.entry("สเปคดี", List.of("สเปคดี", "สเปกดี", "สเปคแรง", "สเปกแรง", "สเปคสูง", "สเปกสูง",
                    "สเปคเทพ", "สเปกเทพ", "high spec", "good spec")));

    /**
     * คำทั่วไปในคำถามที่ไม่ได้บอกเงื่อนไข — ตัดทิ้งก่อนดูว่าเหลือคำที่ไม่รู้จักไหม (ถ้าเหลือ = ถาม AI สำรองเรื่องคุณสมบัติ)
     * เรียงยาวก่อนตอนตัด; คำภาษาอังกฤษตัดแบบทั้งคำ
     */
    private static final List<String> FILLER_TERMS = List.of(
            "แนะนำ", "ช่วย", "หน่อย", "ขอ", "อยากได้", "อยาก", "ต้องการ", "หา", "ซื้อ", "ใช้", "สำหรับ", "เอาไว้", "ไว้",
            "แบบ", "รุ่น", "ตัว", "อัน", "ชิ้น", "เครื่อง", "ไหน", "อะไร", "ดี", "ที่", "ให้", "มี", "เป็น", "และ", "กับ",
            "หรือ", "ด้วย", "ของ", "ครับ", "ค่ะ", "คะ", "คับ", "จ้า", "จ้ะ", "นะ", "บ้าง", "ไหม", "มั้ย", "ได้",
            "งบประมาณ", "งบ", "ราคา", "บาท", "ไม่เกิน", "ต่ำกว่า", "น้อยกว่า", "มากกว่า", "ประมาณ", "ช่วง", "ถึง", "แถว",
            "พัน", "หมื่น", "แสน", "ละ", "ๆ", "สัก", "คุ้ม", "เบา", "ทั่วไป", "หลัก", "นิดหน่อย",
            "thb", "baht", "k", "budget", "under", "below", "for", "a", "an", "the", "with", "and", "or", "best", "good",
            "recommend", "need", "want", "please", "some", "any");

    // ขอราคาเทียบกับผลก่อนหน้า ("ถูกกว่านี้") — ยังไม่มีกฎว่าลดจากราคาไหนเท่าไร จึงถามตัวเลขกลับ ไม่เดางบให้
    private static final List<String> RELATIVE_PRICE_TERMS =
            List.of("ถูกกว่า", "แพงกว่า", "ถูกลง", "cheaper", "more expensive");

    /**
     * คำพ้อง/รูปสะกดที่พบบ่อยของแต่ละหมวด (hardcode — งานนี้ไม่ต้องรองรับแก้ผ่าน DB) key = categoryKey จริงใน DB
     * ไม่ต้องใส่รูปที่ต่างกันแค่วรรณยุกต์/ไม้ไต่คู้/การันต์ เพราะถูก normalize ทิ้งก่อนเทียบแล้ว
     * ชื่อหมวด (name) และ categoryKey ใน DB ถูกใช้เป็นคำค้นอัตโนมัติอยู่แล้ว ตารางนี้เป็นคำเสริมเท่านั้น
     * คำภาษาอังกฤษต้องตรงทั้งคำ (ดู termMatches) — "ram" จะไม่ไปตรงกับ "program"
     */
    private static final Map<String, List<String>> CATEGORY_SYNONYMS = Map.ofEntries(
            Map.entry("Notebook", List.of("โน้ตบุ๊ก", "โน้ตบุ๊ค", "โน้ตบุก", "notebook", "notebooks", "laptop", "laptops",
                    "แล็ปท็อป", "แล็บท็อป", "คอมพกพา", "คอมพิวเตอร์พกพา")),
            Map.entry("Mouse", List.of("เมาส์", "เม้าส์", "mouse", "mice", "mouses")),
            Map.entry("Mouse Pad", List.of("แผ่นรองเมาส์", "แผ่นรองเม้าส์", "mouse pad", "mouse pads", "mousepad", "mousepads")),
            Map.entry("Keyboard", List.of("คีย์บอร์ด", "คีบอร์ด", "แป้นพิมพ์", "keyboard", "keyboards")),
            // "จอ" เดี่ยว ๆ ก็หมายถึงจอภาพ — "การ์ดจอ" (ฮาร์ดแวร์) ยาวกว่าจึงชนะ ไม่ถูกนับเป็นจอ
            Map.entry("Monitor", List.of("จอมอนิเตอร์", "มอนิเตอร์", "จอคอม", "จอคอมพิวเตอร์", "จอภาพ", "จอ", "monitor", "monitors")),
            Map.entry("Headphone", List.of("หูฟัง", "หูฟังไร้สาย", "หูฟังบลูทูธ", "เฮดโฟน", "เฮดเซ็ต",
                    "earphone", "earphones", "headphone", "headphones", "headset", "headsets",
                    "earbud", "earbuds", "หูฟังเกมมิ่ง")),
            Map.entry("Printer", List.of("ปริ้นเตอร์", "ปรินเตอร์", "พรินเตอร์", "เครื่องปริ้น", "เครื่องปรินท์",
                    "เครื่องพิมพ์", "printer", "printers")),
            Map.entry("Speaker", List.of("ลำโพง", "speaker", "speakers", "soundbar")),
            Map.entry("Accessories", List.of("accessory", "พาวเวอร์แบงค์", "แบตสำรอง", "power bank")),
            Map.entry("Computer Hardware", List.of("ฮาร์ดแวร์", "การ์ดจอ", "hardware", "แรม", "ซีพียู")),
            Map.entry("Computer Set,Computer / PC", List.of("คอมเซ็ต", "คอมพิวเตอร์ตั้งโต๊ะ", "คอมตั้งโต๊ะ", "คอมประกอบ",
                    "คอมเล่นเกม")),
            // ประเภทที่ร้านยังไม่มีขาย — ใส่ไว้เพื่อ "กัน" ไม่ให้คำสั้นกว่าข้างในไปตรงกับหมวดอื่น
            // และตอบผู้ใช้ว่ายังไม่มีสินค้าประเภทนี้ (ถ้าวันหนึ่งมีใน DB ก็จะถูกใช้เป็นหมวดปกติทันที)
            Map.entry("Smartphone", List.of("มือถือ", "สมาร์ทโฟน", "โทรศัพท์มือถือ", "smartphone", "smartphones", "iphone")),
            Map.entry("Tablet", List.of("แท็บเล็ต", "แทบเล็ต", "tablet", "tablets", "ipad")),
            Map.entry("Smartwatch", List.of("สมาร์ทวอทช์", "นาฬิกาอัจฉริยะ", "smartwatch", "smartwatches"))
    );

    private static final Pattern ASCII_TERM = Pattern.compile("[a-z0-9 /.\\-]+");

    private final CategoryGroupRepository categoryGroupRepository;
    private final ProductRepository productRepository;
    private final CategoryPriceRangeCache priceRangeCache;

    public RecommendationQueryParser(CategoryGroupRepository categoryGroupRepository,
                                      ProductRepository productRepository,
                                      CategoryPriceRangeCache priceRangeCache) {
        this.categoryGroupRepository = categoryGroupRepository;
        this.productRepository = productRepository;
        this.priceRangeCache = priceRangeCache;
    }

    /**
     * @param unsupportedCategory true เมื่อผู้ใช้ระบุประเภทสินค้าที่รู้จักแต่ยังไม่มีในระบบ (เช่น มือถือ) — category จะเป็น null
     * @param unknownBrand        แบรนด์ที่ผู้ใช้ระบุแต่ร้านไม่มีขาย (เช่น Apple) — ใช้แจ้งผู้ใช้ ไม่ได้ใช้กรองสินค้า
     * @param requestedQuantity   จำนวนสินค้าที่ขอ (clamp แล้วเป็น 1-10) หรือ null ถ้าไม่ได้ระบุ
     * @param priceTier           ระดับราคาจากคำเชิงคุณภาพ — เป็น NONE เสมอเมื่อผู้ใช้พิมพ์ตัวเลขราคาเอง (ตัวเลขชนะ ไม่รวมกัน)
     * @param priceTierTerm       คำที่ทำให้ได้ priceTier (เช่น "นักศึกษา") ใช้แจ้งผู้ใช้ว่าตีความจากคำไหน
     * @param persona             persona เดียวที่ผู้ใช้ระบุ (NONE ถ้าไม่ระบุ หรือระบุหลายแบบ) — ไม่นับเป็นเงื่อนไขใน isUnderstood()
     *                            เพราะใช้ได้แค่จัดลำดับในหมวดที่มีสเปก RAM/GPU
     * @param unsupportedFeatures ป้ายของคุณสมบัติที่ผู้ใช้ขอแต่ระบบยังกรองไม่ได้ (เช่น "ไร้สาย/บลูทูธ") — ไม่นับใน isUnderstood()
     * @param relativePrice       ผู้ใช้ขอราคาเทียบกับผลก่อนหน้า ("ถูกกว่านี้") โดยไม่ได้พิมพ์ตัวเลข — ยังไม่รองรับ ต้องถามตัวเลขกลับ
     * @param conflictingPersonas เจอ persona มากกว่าหนึ่งแบบในข้อความเดียว (เรียงตาม enum) — ไม่เดาว่าแบบไหนหลัก ต้องถามผู้ใช้
     * @param conflictingBrands   เจอแบรนด์ในร้านมากกว่าหนึ่งแบรนด์ ("asus กับ acer") — brand เป็น null ไม่เลือกแทนผู้ใช้ ต้องถาม
     * @param features            คุณสมบัติที่ผู้ใช้ขอ (ProductFeature — "เกมมิ่ง", "ไร้สาย") ใช้จัดอันดับ ไม่ใช่ตัวกรอง
     * @param hasUnknownWords     ข้อความมีคำที่กฎไม่รู้จัก (ไม่ใช่หมวด/แบรนด์/ราคา/คุณสมบัติ/คำทั่วไป) — ใช้ตัดสินว่าจะถาม AI สำรองไหม
     * @param specs               เงื่อนไขสเปค ("RAM เกิน 16", "จอ 27 นิ้ว", "rtx 4060") ใช้กรองสินค้าจริงด้วย SpecFilter
     */
    public record ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                              boolean unsupportedCategory, String unknownBrand,
                              Integer requestedQuantity, PriceTier priceTier, String priceTierTerm,
                              Persona persona, List<String> unsupportedFeatures, boolean relativePrice,
                              List<Persona> conflictingPersonas, List<String> conflictingBrands,
                              List<ProductFeature> features, boolean hasUnknownWords, List<SpecQuery.Constraint> specs) {

        public ParsedQuery {
            unsupportedFeatures = unsupportedFeatures == null ? List.of() : List.copyOf(unsupportedFeatures);
            conflictingPersonas = conflictingPersonas == null ? List.of() : List.copyOf(conflictingPersonas);
            conflictingBrands = conflictingBrands == null ? List.of() : List.copyOf(conflictingBrands);
            features = features == null ? List.of() : List.copyOf(features);
            specs = specs == null ? List.of() : List.copyOf(specs);
        }

        public ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                           boolean unsupportedCategory, String unknownBrand,
                           Integer requestedQuantity, PriceTier priceTier, String priceTierTerm,
                           Persona persona, List<String> unsupportedFeatures, boolean relativePrice,
                           List<Persona> conflictingPersonas, List<String> conflictingBrands,
                           List<ProductFeature> features, boolean hasUnknownWords) {
            this(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand, requestedQuantity, priceTier,
                    priceTierTerm, persona, unsupportedFeatures, relativePrice, conflictingPersonas, conflictingBrands,
                    features, hasUnknownWords, List.of());
        }

        public ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                           boolean unsupportedCategory, String unknownBrand,
                           Integer requestedQuantity, PriceTier priceTier, String priceTierTerm,
                           Persona persona, List<String> unsupportedFeatures, boolean relativePrice,
                           List<Persona> conflictingPersonas, List<String> conflictingBrands) {
            this(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand, requestedQuantity, priceTier,
                    priceTierTerm, persona, unsupportedFeatures, relativePrice, conflictingPersonas, conflictingBrands,
                    List.of(), false);
        }

        /** สำเนาที่เปลี่ยนแค่คุณสมบัติ (จาก AI สำรอง หรือสืบทอดจากข้อความก่อนหน้า) */
        public ParsedQuery withFeatures(List<ProductFeature> newFeatures) {
            return new ParsedQuery(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand, requestedQuantity,
                    priceTier, priceTierTerm, persona, unsupportedFeatures, relativePrice, conflictingPersonas,
                    conflictingBrands, newFeatures, hasUnknownWords, specs);
        }

        public ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                           boolean unsupportedCategory, String unknownBrand,
                           Integer requestedQuantity, PriceTier priceTier, String priceTierTerm,
                           Persona persona, List<String> unsupportedFeatures, boolean relativePrice,
                           List<Persona> conflictingPersonas) {
            this(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand, requestedQuantity, priceTier,
                    priceTierTerm, persona, unsupportedFeatures, relativePrice, conflictingPersonas, List.of());
        }

        public ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                           boolean unsupportedCategory, String unknownBrand,
                           Integer requestedQuantity, PriceTier priceTier, String priceTierTerm,
                           Persona persona, List<String> unsupportedFeatures, boolean relativePrice) {
            this(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand,
                    requestedQuantity, priceTier, priceTierTerm, persona, unsupportedFeatures, relativePrice, List.of());
        }

        public ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                           boolean unsupportedCategory, String unknownBrand,
                           Integer requestedQuantity, PriceTier priceTier, String priceTierTerm, Persona persona) {
            this(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand,
                    requestedQuantity, priceTier, priceTierTerm, persona, List.of(), false);
        }

        public ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                           boolean unsupportedCategory, String unknownBrand) {
            this(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand, null, PriceTier.NONE, null);
        }

        public ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                           boolean unsupportedCategory, String unknownBrand,
                           Integer requestedQuantity, PriceTier priceTier, String priceTierTerm) {
            this(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand,
                    requestedQuantity, priceTier, priceTierTerm, Persona.NONE);
        }

        /** มีเงื่อนไขให้กรอง/เรียงอย่างน้อย 1 อย่าง — เช่น "อยากได้ asus งบ 20000" ไม่มีหมวดแต่มีแบรนด์และงบ ก็ค้นทุกหมวดได้ */
        public boolean isUnderstood() {
            return category != null || brand != null || minPrice != null || maxPrice != null
                    || (priceTier != null && priceTier != PriceTier.NONE);
        }
    }

    private record Quantity(Integer value, String remainingText) {
    }

    private record TierMatch(PriceTier tier, String term) {
        static final TierMatch NONE = new TierMatch(PriceTier.NONE, null);
    }

    private record PriceRange(BigDecimal min, BigDecimal max) {
    }

    /** คำค้นหนึ่งคำที่ชี้ไปยัง categoryKey หนึ่ง (inDb = มีหมวดนี้ใน category_group จริง) */
    private record CategoryTerm(String normalizedTerm, String categoryKey, boolean inDb, boolean ascii) {
    }

    /** ตำแหน่งที่คำค้นไปตรงในข้อความ (ช่วง [start, end) ของข้อความที่ normalize แล้ว) */
    private record TermMatch(CategoryTerm term, int start, int end) {
        int length() {
            return end - start;
        }

        boolean isInside(TermMatch other) {
            return other != this && other.start <= start && end <= other.end && other.length() > length();
        }
    }

    private record CategoryResult(String categoryKey, boolean unsupported) {
    }

    public ParsedQuery parse(String message) {
        String lower = message.toLowerCase(Locale.ROOT);

        Quantity quantity = extractQuantity(lower);
        String normalized = normalize(lower);
        List<TermMatch> categoryMatches = findCategoryMatches(normalized);
        CategoryResult category = extractCategory(categoryMatches);
        // สเปคก่อนงบ: ตัดวลีสเปคออก "RAM ไม่เกิน 16" / "จอ 24 นิ้ว" จะได้ไม่กลายเป็นงบ 16 / 24 บาท (ต้องรู้หมวดก่อน เช่น Hz ของเมาส์)
        SpecQuery.Extracted specs = SpecQuery.extract(quantity.remainingText(), category.categoryKey());
        PriceRange priceRange = extractPriceRange(expandAmountUnits(specs.remainingText()));
        List<String> catalogBrands = productRepository.findAllDistinctBrands().stream()
                .filter(BrandDictionary::isRealBrand)
                .toList();
        // หลายแบรนด์ในข้อความเดียว = ไม่รู้ว่าแบรนด์ไหนหลัก -> ไม่กรองแบรนด์ใดเลย ส่งรายการไปให้ service ถามผู้ใช้
        // (เดิมเลือกแบรนด์แรกตามลำดับตัวอักษรเงียบ ๆ: "asus กับ acer" ได้ ACER อย่างเดียว)
        List<String> brands = extractBrands(lower, catalogBrands);
        String brand = brands.size() == 1 ? brands.get(0) : null;
        List<String> conflictingBrands = brands.size() > 1 ? brands : List.of();
        String unknownBrand = !brands.isEmpty() ? null
                : BrandDictionary.findBrandOutsideCatalog(lower, catalogBrands).orElse(null);

        // ตัวเลขที่ผู้ใช้พิมพ์เองชนะคำเชิงคุณภาพเสมอ — ทิ้ง tier ไปทั้งหมด ไม่เอามารวมกับตัวเลข
        boolean explicitPrice = priceRange.min() != null || priceRange.max() != null;
        // "ราคาถูกกว่านี้" มีคำว่า "ราคาถูก" อยู่ข้างใน แต่หมายถึงเทียบกับผลก่อนหน้า ไม่ใช่กลุ่มราคาประหยัดของหมวด
        boolean relativePrice = !explicitPrice && containsAnyTerm(normalized, RELATIVE_PRICE_TERMS);
        TierMatch tier = explicitPrice || relativePrice ? TierMatch.NONE : extractPriceTier(normalized, categoryMatches);
        if (tier.tier() != PriceTier.NONE) {
            // percentile ผูกกับหมวด จึงต้องทำหลัง extractCategory — ไม่รู้หมวด/ไม่มีข้อมูลราคา ก็ไม่กรองราคา (ยังเรียงตาม tier)
            priceRange = priceRangeCache.boundsFor(category.categoryKey())
                    .map(b -> tier.tier() == PriceTier.BUDGET
                            ? new PriceRange(null, b.budgetMax())
                            : new PriceRange(b.premiumMin(), null))
                    .orElse(priceRange);
        }

        // หลาย persona ในข้อความเดียว = ไม่รู้ว่าแบบไหนหลัก -> ไม่ใช้สักแบบ ส่งรายการไปให้ service ถามผู้ใช้
        List<Persona> personas = extractPersonas(normalized);
        Persona persona = personas.size() == 1 ? personas.get(0) : Persona.NONE;
        List<Persona> conflictingPersonas = personas.size() > 1 ? personas : List.of();

        List<ProductFeature> features = extractFeatures(normalized);
        boolean unknownWords = hasUnknownWords(normalized, categoryMatches, brands, specs.matchedPhrases());

        return new ParsedQuery(category.categoryKey(), priceRange.min(), priceRange.max(), brand,
                category.unsupported(), unknownBrand, quantity.value(), tier.tier(), tier.term(),
                persona, extractUnsupportedFeatures(normalized), relativePrice, conflictingPersonas, conflictingBrands,
                features, unknownWords, specs.constraints());
    }

    /** คุณสมบัติที่ผู้ใช้ขอ (เรียงตาม enum) — "หูฟังเกมมิ่ง" ได้ทั้งหมวดหูฟังและคุณสมบัติเกมมิ่ง */
    static List<ProductFeature> extractFeatures(String normalizedMessage) {
        List<ProductFeature> out = new ArrayList<>();
        for (ProductFeature f : ProductFeature.values()) {
            if (containsAnyTerm(normalizedMessage, f.queryTerms())) {
                out.add(f);
            }
        }
        return out;
    }

    /**
     * ตัดทุกคำที่รู้จักออก (หมวด, แบรนด์, คุณสมบัติ, persona, ระดับราคา, ตัวเลข/หน่วย, คำทั่วไป) แล้วดูว่าเหลืออะไรไหม
     * เหลือ = มีคำที่กฎไม่รู้จัก (เช่น "ฟังเพลงคลาสสิก") — ให้ AI สำรองช่วยเลือกคุณสมบัติจากพจนานุกรม
     */
    private static boolean hasUnknownWords(String normalizedMessage, List<TermMatch> categoryMatches, List<String> brands,
                                           List<String> specPhrases) {
        StringBuilder masked = new StringBuilder(normalizedMessage);
        for (TermMatch m : categoryMatches) {
            for (int i = m.start(); i < m.end() && i < masked.length(); i++) {
                masked.setCharAt(i, ' ');
            }
        }
        String s = masked.toString();
        List<String> known = new ArrayList<>(FILLER_TERMS);
        brands.forEach(b -> known.add(b.toLowerCase(Locale.ROOT)));
        for (ProductFeature f : ProductFeature.values()) {
            known.addAll(f.queryTerms());
        }
        PERSONA_TERMS.forEach(e -> known.addAll(e.getValue()));
        UNSUPPORTED_FEATURE_TERMS.forEach(e -> known.addAll(e.getValue()));
        known.addAll(BUDGET_TERMS);
        known.addAll(PREMIUM_TERMS);
        known.addAll(RELATIVE_PRICE_TERMS);
        known.addAll(specPhrases); // วลีสเปคที่อ่านได้แล้ว ("ram เกิน 16") ไม่ใช่คำที่ไม่รู้จัก
        known.sort(Comparator.comparingInt(String::length).reversed());
        for (String term : known) {
            String t = normalize(term.toLowerCase(Locale.ROOT));
            if (t.isBlank()) {
                continue;
            }
            s = ASCII_TERM.matcher(t).matches()
                    ? s.replaceAll("(?<![a-z0-9])" + Pattern.quote(t) + "(?![a-z0-9])", " ")
                    : s.replace(t, " ");
        }
        // ตัวเลข/ราคา/เครื่องหมาย และอักษรเดี่ยว ๆ ไม่นับ
        String rest = s.replaceAll("[0-9.,/\\\\\\-+*()\\[\\]{}!?:;'\"฿%~]", " ").trim();
        for (String word : rest.split("\\s+")) {
            if (word.codePointCount(0, word.length()) >= 2) {
                return true;
            }
        }
        return false;
    }

    private static List<String> extractUnsupportedFeatures(String normalizedMessage) {
        return UNSUPPORTED_FEATURE_TERMS.stream()
                .filter(e -> containsAnyTerm(normalizedMessage, e.getValue()))
                .map(Map.Entry::getKey)
                .toList();
    }

    /** ทุก persona ที่เจอในข้อความ (เรียงตาม enum ไม่ใช่ตามตำแหน่งในประโยค) — ไม่ตัดสินว่าแบบไหนหลัก */
    private static List<Persona> extractPersonas(String normalizedMessage) {
        StringBuilder masked = new StringBuilder(normalizedMessage);
        for (String phrase : NON_PERSONA_PHRASES) {
            String p = normalize(phrase);
            for (int idx = masked.indexOf(p); idx >= 0; idx = masked.indexOf(p, idx + 1)) {
                blank(masked, idx, idx + p.length());
            }
        }
        String text = masked.toString();
        return PERSONA_TERMS.stream()
                .filter(e -> containsAnyTerm(text, e.getValue()))
                .map(Map.Entry::getKey)
                .toList();
    }

    private static boolean containsAnyTerm(String normalizedMessage, List<String> terms) {
        for (String term : terms) {
            String t = normalize(term);
            for (int idx = normalizedMessage.indexOf(t); idx >= 0; idx = normalizedMessage.indexOf(t, idx + 1)) {
                if (!ASCII_TERM.matcher(t).matches() || isWordBoundary(normalizedMessage, idx, idx + t.length())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** คืนจำนวนที่ขอ (clamp 1-10) และข้อความที่ตัดส่วนบอกจำนวนออกแล้ว เพื่อส่งต่อให้ regex ราคา */
    private Quantity extractQuantity(String lowerMessage) {
        Integer value = null;
        String remaining = lowerMessage;

        Matcher range = QUANTITY_RANGE_PATTERN.matcher(remaining);
        if (range.find()) {
            value = Math.max(Integer.parseInt(range.group(1)), Integer.parseInt(range.group(2)));
            remaining = range.replaceAll(" ");
        }
        Matcher single = QUANTITY_PATTERN.matcher(remaining);
        if (single.find()) {
            value = value != null ? value : Integer.parseInt(single.group(1));
            remaining = single.replaceAll(" ");
        }
        Matcher one = QUANTITY_ONE_PATTERN.matcher(remaining);
        if (one.find()) {
            value = value != null ? value : 1;
            remaining = one.replaceAll(" ");
        }

        if (value != null) {
            value = Math.max(MIN_QUANTITY, Math.min(MAX_QUANTITY, value));
        }
        return new Quantity(value, remaining);
    }

    /**
     * หาคำบอกระดับราคาในข้อความ (เทียบแบบ normalize เหมือนชื่อหมวด)
     * ส่วนที่เป็นชื่อหมวด (เช่น "แล็ปท็อปสุดคุ้ม") และวลีที่ไม่เกี่ยวกับราคา (เช่น "ประหยัดหมึก") ถูกตัดทิ้งก่อน
     * ถ้าเจอทั้งกลุ่มประหยัดและพรีเมียม ถือว่ากำกวม -> NONE ไม่เดา
     */
    private TierMatch extractPriceTier(String normalizedMessage, List<TermMatch> categoryMatches) {
        StringBuilder masked = new StringBuilder(normalizedMessage);
        for (TermMatch m : categoryMatches) {
            blank(masked, m.start(), m.end());
        }
        for (String phrase : NON_PRICE_PHRASES) {
            String p = normalize(phrase);
            for (int idx = masked.indexOf(p); idx >= 0; idx = masked.indexOf(p, idx + 1)) {
                blank(masked, idx, idx + p.length());
            }
        }
        String text = masked.toString();

        String budget = firstTermIn(text, BUDGET_TERMS);
        String premium = firstTermIn(text, PREMIUM_TERMS);
        if (budget != null && premium == null) {
            return new TierMatch(PriceTier.BUDGET, budget);
        }
        if (premium != null && budget == null) {
            return new TierMatch(PriceTier.PREMIUM, premium);
        }
        return TierMatch.NONE;
    }

    private static String firstTermIn(String normalizedText, List<String> terms) {
        return terms.stream().filter(t -> normalizedText.contains(normalize(t))).findFirst().orElse(null);
    }

    private static void blank(StringBuilder sb, int start, int end) {
        for (int i = start; i < end; i++) {
            sb.setCharAt(i, ' ');
        }
    }

    /** "20k" -> "20000", "2 หมื่น" -> "20000", "1-2 หมื่น" -> "10000-20000" (หน่วยท้ายช่วงใช้กับทั้งสองตัวเลข) */
    static String expandAmountUnits(String lowerMessage) {
        String ranged = AMOUNT_UNIT_RANGE_PATTERN.matcher(lowerMessage).replaceAll(m -> {
            BigDecimal multiplier = UNIT_MULTIPLIERS.get(m.group(4));
            return scaled(m.group(1), multiplier) + " " + m.group(2) + " " + scaled(m.group(3), multiplier);
        });
        return AMOUNT_UNIT_PATTERN.matcher(ranged)
                .replaceAll(m -> scaled(m.group(1), UNIT_MULTIPLIERS.get(m.group(2))));
    }

    private static String scaled(String number, BigDecimal multiplier) {
        return new BigDecimal(number).multiply(multiplier).stripTrailingZeros().toPlainString();
    }

    private PriceRange extractPriceRange(String lowerMessage) {
        Matcher rangeMatcher = PRICE_RANGE_PATTERN.matcher(lowerMessage);
        if (rangeMatcher.find()) {
            // group 1-2 = แบบมีคำนำหน้า, group 3-4 = แบบมี "บาท" ต่อท้าย
            boolean prefixed = rangeMatcher.group(1) != null;
            BigDecimal a = parseDigits(rangeMatcher.group(prefixed ? 1 : 3));
            BigDecimal b = parseDigits(rangeMatcher.group(prefixed ? 2 : 4));
            if (a != null && b != null) {
                return a.compareTo(b) <= 0 ? new PriceRange(a, b) : new PriceRange(b, a);
            }
        }

        BigDecimal max = extractMaxPrice(lowerMessage);
        BigDecimal min = extractMinPrice(lowerMessage);
        return new PriceRange(min, max);
    }

    private BigDecimal extractMaxPrice(String lowerMessage) {
        Matcher m = BUDGET_KEYWORD_PATTERN.matcher(lowerMessage);
        if (m.find()) {
            return parseDigits(m.group(1));
        }
        m = BUDGET_SUFFIX_PATTERN.matcher(lowerMessage);
        if (m.find()) {
            return parseDigits(m.group(1));
        }
        return null;
    }

    private BigDecimal extractMinPrice(String lowerMessage) {
        Matcher m = MIN_PRICE_PATTERN.matcher(lowerMessage);
        if (m.find()) {
            return parseDigits(m.group(1));
        }
        return null;
    }

    private BigDecimal parseDigits(String raw) {
        String digitsOnly = raw.replace(",", "");
        if (digitsOnly.isBlank()) {
            return null;
        }
        return new BigDecimal(digitsOnly);
    }

    /**
     * หาหมวดจากข้อความด้วยกติกา "คำที่ยาวที่สุดชนะ":
     * 1) หาทุกคำค้น (ชื่อหมวด, categoryKey, synonym) ที่ปรากฏในข้อความ
     * 2) ตัดคำที่อยู่ "ข้างใน" คำอื่นที่ยาวกว่าทิ้ง — "เมาส์" ใน "แผ่นรองเมาส์" จึงไม่ถูกนับ
     * 3) ถ้ายังเหลือหลายหมวด (เช่น "คีย์บอร์ดกับเมาส์") เลือกคำที่ขึ้นก่อนในประโยค
     * ถ้าคำที่ชนะเป็นประเภทที่ยังไม่มีใน DB -> ไม่ตีความเป็นหมวดอื่น แต่แจ้งว่า unsupported
     */
    private CategoryResult extractCategory(List<TermMatch> matches) {
        return matches.stream()
                .filter(m -> matches.stream().noneMatch(m::isInside))
                .min(Comparator.comparingInt(TermMatch::start)
                        .thenComparing(Comparator.comparingInt(TermMatch::length).reversed()))
                .map(m -> m.term().inDb()
                        ? new CategoryResult(m.term().categoryKey(), false)
                        : new CategoryResult(null, true))
                .orElse(new CategoryResult(null, false));
    }

    /** ทุกตำแหน่งในข้อความ (normalize แล้ว) ที่ตรงกับคำค้นของหมวดใดหมวดหนึ่ง */
    private List<TermMatch> findCategoryMatches(String normalizedMessage) {
        List<TermMatch> matches = new ArrayList<>();
        for (CategoryTerm term : buildCategoryTerms()) {
            int from = 0;
            int idx;
            while ((idx = normalizedMessage.indexOf(term.normalizedTerm(), from)) >= 0) {
                int end = idx + term.normalizedTerm().length();
                if (!term.ascii() || isWordBoundary(normalizedMessage, idx, end)) {
                    matches.add(new TermMatch(term, idx, end));
                }
                from = idx + 1;
            }
        }
        return matches;
    }

    private List<CategoryTerm> buildCategoryTerms() {
        List<CategoryTerm> terms = new ArrayList<>();
        Set<String> keysInDb = new HashSet<>();
        for (CategoryGroup group : categoryGroupRepository.findAllByOrderBySortOrderAsc()) {
            String key = group.getCategoryKey();
            if (key == null || key.isBlank()) {
                continue; // เฉพาะ leaf ที่มี categoryKey เท่านั้นที่ map ไปยัง products.category ได้จริง
            }
            keysInDb.add(key);
            if (group.getName() != null) {
                addTerm(terms, group.getName(), key, true);
            }
            for (String keyPart : key.split(",")) {
                addTerm(terms, keyPart, key, true);
            }
            CATEGORY_SYNONYMS.getOrDefault(key, List.of()).forEach(s -> addTerm(terms, s, key, true));
        }
        CATEGORY_SYNONYMS.forEach((key, synonyms) -> {
            if (!keysInDb.contains(key)) {
                synonyms.forEach(s -> addTerm(terms, s, key, false));
            }
        });
        return terms;
    }

    private void addTerm(List<CategoryTerm> terms, String raw, String categoryKey, boolean inDb) {
        String normalized = normalize(raw.toLowerCase(Locale.ROOT)).trim();
        if (!normalized.isEmpty()) {
            terms.add(new CategoryTerm(normalized, categoryKey, inDb, ASCII_TERM.matcher(normalized).matches()));
        }
    }

    /** คำภาษาอังกฤษต้องไม่ติดกับตัวอักษร/ตัวเลขอังกฤษตัวอื่น (ภาษาไทยไม่มีช่องว่างระหว่างคำ จึงเทียบแบบ substring) */
    private static boolean isWordBoundary(String s, int start, int end) {
        boolean leftOk = start == 0 || !isAsciiAlnum(s.charAt(start - 1));
        boolean rightOk = end == s.length() || !isAsciiAlnum(s.charAt(end));
        return leftOk && rightOk;
    }

    private static boolean isAsciiAlnum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    static String normalize(String s) {
        return THAI_SPELLING_MARKS.matcher(s).replaceAll("");
    }

    /**
     * ทุกแบรนด์ในร้านที่ข้อความพูดถึง (ตามลำดับใน catalog) — ไม่ผูกกับหมวดที่ match ได้ ทำงานได้แม้ extractCategory() คืน null
     * เทียบแบบทั้งคำ ("HP" ไม่ไปตรงกับ "php") ไม่นับแบรนด์ "Unknown" ของข้อมูลที่ไม่ระบุแบรนด์
     * แบรนด์ที่ต่างกันแค่ตัวพิมพ์ใน DB ("Why"/"WHY") นับเป็นแบรนด์เดียว (ใช้ตัวแรก) และตัดชื่อที่อยู่ในชื่อแบรนด์อื่นที่ยาวกว่าทิ้ง
     */
    private List<String> extractBrands(String lowerMessage, List<String> catalogBrands) {
        Map<String, String> byLower = new LinkedHashMap<>();
        catalogBrands.stream()
                .filter(b -> BrandDictionary.mentions(lowerMessage, b))
                .forEach(b -> byLower.putIfAbsent(b.toLowerCase(Locale.ROOT), b));
        return byLower.entrySet().stream()
                .filter(e -> byLower.keySet().stream()
                        .noneMatch(other -> !other.equals(e.getKey()) && BrandDictionary.mentions(other, e.getKey())))
                .map(Map.Entry::getValue)
                .toList();
    }
}
