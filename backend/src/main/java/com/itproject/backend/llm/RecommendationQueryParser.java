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

    // เอาไว้จับตัวเลขงบประมาณสูงสุด เช่น "งบ 20000", "งบไม่เกิน 20,000", "ราคาไม่เกิน 20000", "20000 บาท", "ไม่เกิน 30000"
    private static final Pattern BUDGET_KEYWORD_PATTERN =
            Pattern.compile("(?:งบไม่เกิน|งบ|ราคาไม่เกิน|ไม่เกิน)\\s*[:\\-]?\\s*([\\d,]+)");
    private static final Pattern BUDGET_SUFFIX_PATTERN =
            Pattern.compile("([\\d,]+)\\s*บาท");

    // ช่วงราคา เช่น "งบ 10000-20000", "ระหว่าง 10000 ถึง 20000", "10000-20000 บาท" — ต้องมีตัวเลข 2 ตัวเชื่อมด้วย - หรือ ถึง
    private static final Pattern PRICE_RANGE_PATTERN =
            Pattern.compile("(?:งบ|ระหว่าง)?\\s*([\\d,]+)\\s*(?:-|ถึง)\\s*([\\d,]+)\\s*(?:บาท)?");

    // งบขั้นต่ำ เช่น "ตั้งแต่ 15000", "อย่างน้อย 15000", "ขั้นต่ำ 15000"
    private static final Pattern MIN_PRICE_PATTERN =
            Pattern.compile("(?:ตั้งแต่|อย่างน้อย|ขั้นต่ำ)\\s*[:\\-]?\\s*([\\d,]+)");

    // จำนวนสินค้าที่ขอ เช่น "ขอ 3 ชิ้น", "3-5 อัน", "อันเดียว" — ต้องจับและตัดออกก่อนเข้า regex ราคา ไม่งั้น "3-5 ชิ้น" กลายเป็นงบ 3-5 บาท
    // ตัวเลขต้องไม่ต่อจากตัวอักษร/ตัวเลขอื่น และยาวไม่เกิน 3 หลัก — "RTX 4060 ตัวไหนดี", "i7 ตัวไหน" จึงไม่ถูกนับเป็นจำนวน
    private static final String COUNT_UNIT = "(?:ชิ้น|อัน|รายการ|ตัว|เครื่อง|รุ่น)";
    private static final Pattern QUANTITY_RANGE_PATTERN =
            Pattern.compile("(?<![\\w.,])(\\d{1,3})\\s*(?:-|ถึง)\\s*(\\d{1,3})\\s*" + COUNT_UNIT);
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
    private static final List<String> BUDGET_TERMS = List.of("นักศึกษา", "ประหยัด", "มือใหม่", "ราคาถูก");
    private static final List<String> PREMIUM_TERMS =
            List.of("พรีเมียม", "หรู", "เรือธง", "รุ่นท็อป", "ตัวท็อป", "ระดับท็อป", "ท็อปสุด");
    // วลีที่มีคำข้างบนอยู่แต่ไม่ได้พูดถึงราคา (เช่น ปริ้นเตอร์ "ประหยัดหมึก") — ตัดทิ้งก่อนหาคำบอกระดับราคา
    private static final List<String> NON_PRICE_PHRASES =
            List.of("ประหยัดไฟ", "ประหยัดหมึก", "ประหยัดพลังงาน", "ประหยัดพื้นที่", "ประหยัดแบต");

    public enum PriceTier { BUDGET, PREMIUM, NONE }

    /**
     * คำพ้อง/รูปสะกดที่พบบ่อยของแต่ละหมวด (hardcode — งานนี้ไม่ต้องรองรับแก้ผ่าน DB) key = categoryKey จริงใน DB
     * ไม่ต้องใส่รูปที่ต่างกันแค่วรรณยุกต์/ไม้ไต่คู้/การันต์ เพราะถูก normalize ทิ้งก่อนเทียบแล้ว
     * ชื่อหมวด (name) และ categoryKey ใน DB ถูกใช้เป็นคำค้นอัตโนมัติอยู่แล้ว ตารางนี้เป็นคำเสริมเท่านั้น
     * คำภาษาอังกฤษต้องตรงทั้งคำ (ดู termMatches) — "ram" จะไม่ไปตรงกับ "program"
     */
    private static final Map<String, List<String>> CATEGORY_SYNONYMS = Map.ofEntries(
            Map.entry("Notebook", List.of("โน้ตบุ๊ก", "โน้ตบุ๊ค", "โน้ตบุก", "notebook", "laptop",
                    "แล็ปท็อป", "แล็บท็อป", "คอมพกพา", "คอมพิวเตอร์พกพา")),
            Map.entry("Mouse", List.of("เมาส์", "เม้าส์", "mouse")),
            Map.entry("Mouse Pad", List.of("แผ่นรองเมาส์", "แผ่นรองเม้าส์", "mouse pad", "mousepad")),
            Map.entry("Keyboard", List.of("คีย์บอร์ด", "คีบอร์ด", "แป้นพิมพ์", "keyboard")),
            Map.entry("Monitor", List.of("จอมอนิเตอร์", "มอนิเตอร์", "จอคอม", "จอคอมพิวเตอร์", "จอภาพ", "monitor")),
            Map.entry("Headphone", List.of("หูฟัง", "หูฟังไร้สาย", "หูฟังบลูทูธ", "เฮดโฟน", "เฮดเซ็ต",
                    "earphone", "headphone", "headset", "หูฟังเกมมิ่ง")),
            Map.entry("Printer", List.of("ปริ้นเตอร์", "ปรินเตอร์", "พรินเตอร์", "เครื่องปริ้น", "เครื่องปรินท์",
                    "เครื่องพิมพ์", "printer")),
            Map.entry("Speaker", List.of("ลำโพง", "speaker")),
            Map.entry("Computer Hardware", List.of("ฮาร์ดแวร์", "hardware")),
            Map.entry("Computer Set,Computer / PC", List.of("คอมเซ็ต", "คอมพิวเตอร์ตั้งโต๊ะ", "คอมตั้งโต๊ะ", "คอมประกอบ")),
            // ประเภทที่ร้านยังไม่มีขาย — ใส่ไว้เพื่อ "กัน" ไม่ให้คำสั้นกว่าข้างในไปตรงกับหมวดอื่น
            // และตอบผู้ใช้ว่ายังไม่มีสินค้าประเภทนี้ (ถ้าวันหนึ่งมีใน DB ก็จะถูกใช้เป็นหมวดปกติทันที)
            Map.entry("Smartphone", List.of("มือถือ", "สมาร์ทโฟน", "โทรศัพท์มือถือ", "smartphone", "iphone")),
            Map.entry("Tablet", List.of("แท็บเล็ต", "แทบเล็ต", "tablet", "ipad")),
            Map.entry("Smartwatch", List.of("สมาร์ทวอทช์", "นาฬิกาอัจฉริยะ", "smartwatch"))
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
     */
    public record ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                              boolean unsupportedCategory, String unknownBrand,
                              Integer requestedQuantity, PriceTier priceTier, String priceTierTerm) {

        public ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand,
                           boolean unsupportedCategory, String unknownBrand) {
            this(category, minPrice, maxPrice, brand, unsupportedCategory, unknownBrand, null, PriceTier.NONE, null);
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
        PriceRange priceRange = extractPriceRange(quantity.remainingText());
        String normalized = normalize(lower);
        List<TermMatch> categoryMatches = findCategoryMatches(normalized);
        CategoryResult category = extractCategory(categoryMatches);
        List<String> catalogBrands = productRepository.findAllDistinctBrands().stream()
                .filter(BrandDictionary::isRealBrand)
                .toList();
        String brand = extractBrand(lower, catalogBrands);
        String unknownBrand = brand != null ? null
                : BrandDictionary.findBrandOutsideCatalog(lower, catalogBrands).orElse(null);

        // ตัวเลขที่ผู้ใช้พิมพ์เองชนะคำเชิงคุณภาพเสมอ — ทิ้ง tier ไปทั้งหมด ไม่เอามารวมกับตัวเลข
        boolean explicitPrice = priceRange.min() != null || priceRange.max() != null;
        TierMatch tier = explicitPrice ? TierMatch.NONE : extractPriceTier(normalized, categoryMatches);
        if (tier.tier() != PriceTier.NONE) {
            // percentile ผูกกับหมวด จึงต้องทำหลัง extractCategory — ไม่รู้หมวด/ไม่มีข้อมูลราคา ก็ไม่กรองราคา (ยังเรียงตาม tier)
            priceRange = priceRangeCache.boundsFor(category.categoryKey())
                    .map(b -> tier.tier() == PriceTier.BUDGET
                            ? new PriceRange(null, b.budgetMax())
                            : new PriceRange(b.premiumMin(), null))
                    .orElse(priceRange);
        }

        return new ParsedQuery(category.categoryKey(), priceRange.min(), priceRange.max(), brand,
                category.unsupported(), unknownBrand, quantity.value(), tier.tier(), tier.term());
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

    private PriceRange extractPriceRange(String lowerMessage) {
        Matcher rangeMatcher = PRICE_RANGE_PATTERN.matcher(lowerMessage);
        if (rangeMatcher.find()) {
            BigDecimal a = parseDigits(rangeMatcher.group(1));
            BigDecimal b = parseDigits(rangeMatcher.group(2));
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
     * ไม่ผูกกับหมวดที่ match ได้ — เทียบกับแบรนด์ทั้งหมดที่มีจริงในระบบ ทำงานได้แม้ extractCategory() คืน null
     * เทียบแบบทั้งคำ ("HP" ไม่ไปตรงกับ "php") และไม่นับแบรนด์ "Unknown" ของข้อมูลที่ไม่ระบุแบรนด์
     */
    private String extractBrand(String lowerMessage, List<String> catalogBrands) {
        return catalogBrands.stream()
                .filter(b -> BrandDictionary.mentions(lowerMessage, b))
                .findFirst()
                .orElse(null);
    }
}
