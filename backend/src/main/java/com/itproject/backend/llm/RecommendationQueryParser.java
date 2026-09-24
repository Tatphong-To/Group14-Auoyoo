package com.itproject.backend.llm;

import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.repository.ProductRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ตัวแยกเงื่อนไขจากข้อความอิสระของผู้ใช้ — เป็น rule-based ล้วน ๆ ไม่ใช้ LLM
 * เพื่อป้องกันไม่ให้ LLM เป็นคนตัดสินใจว่าจะกรองสินค้าอย่างไร
 */
@Component
public class RecommendationQueryParser {

    // ตัดวรรณยุกต์ไทย (่ ้ ๊ ๋) ออกก่อนเทียบชื่อหมวด กันปัญหาสะกดต่างวรรณยุกต์ เช่น "โน๊ตบุ๊ค" vs "โน้ตบุ๊ค"
    private static final Pattern THAI_TONE_MARKS = Pattern.compile("[่-๋]");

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

    // คำพ้องความหมายของหมวดสินค้า (hardcode — งานนี้ไม่ต้องรองรับแก้ผ่าน DB) key = categoryKey จริงใน DB
    private static final Map<String, List<String>> CATEGORY_SYNONYMS = Map.ofEntries(
            Map.entry("Notebook", List.of("แล็ปท็อป", "แลปท็อป", "laptop", "notebook", "คอมพกพา", "คอมพิวเตอร์พกพา")),
            Map.entry("Mouse", List.of("เม้าส์", "mouse")),
            Map.entry("Keyboard", List.of("คีบอร์ด", "แป้นพิมพ์", "keyboard")),
            Map.entry("Monitor", List.of("จอคอม", "จอคอมพิวเตอร์", "จอภาพ", "monitor")),
            Map.entry("Headphone", List.of("หูฟังไร้สาย", "หูฟังบลูทูธ", "earphone", "headphone")),
            Map.entry("Printer", List.of("เครื่องปริ้น", "เครื่องปรินท์", "เครื่องพิมพ์", "printer"))
    );

    private final CategoryGroupRepository categoryGroupRepository;
    private final ProductRepository productRepository;

    public RecommendationQueryParser(CategoryGroupRepository categoryGroupRepository,
                                      ProductRepository productRepository) {
        this.categoryGroupRepository = categoryGroupRepository;
        this.productRepository = productRepository;
    }

    public record ParsedQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String brand) {
        public boolean isUnderstood() {
            return category != null;
        }
    }

    private record PriceRange(BigDecimal min, BigDecimal max) {
    }

    public ParsedQuery parse(String message) {
        String lower = message.toLowerCase(Locale.ROOT);

        PriceRange priceRange = extractPriceRange(lower);
        String category = extractCategory(lower);
        String brand = extractBrand(lower);

        return new ParsedQuery(category, priceRange.min(), priceRange.max(), brand);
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

    /** จับคู่ข้อความกับ name (ไทย) หรือ categoryKey (อังกฤษ) ของ category_group จริงที่ seed ไว้ก่อน แล้วค่อยลองเทียบ synonym ที่ hardcode ไว้ */
    private String extractCategory(String lowerMessage) {
        List<CategoryGroup> groups = categoryGroupRepository.findAllByOrderBySortOrderAsc();
        String normalizedMessage = normalizeThai(lowerMessage);

        for (CategoryGroup group : groups) {
            if (group.getCategoryKey() == null || group.getCategoryKey().isBlank()) {
                continue; // เฉพาะ leaf ที่มี categoryKey เท่านั้นที่ map ไปยัง products.category ได้จริง
            }
            if (group.getName() != null && normalizedMessage.contains(normalizeThai(group.getName().toLowerCase(Locale.ROOT)))) {
                return group.getCategoryKey();
            }
            for (String keyPart : group.getCategoryKey().split(",")) {
                if (lowerMessage.contains(keyPart.trim().toLowerCase(Locale.ROOT))) {
                    return group.getCategoryKey();
                }
            }
        }

        // ชั้นสอง: เทียบกับ synonym ที่ hardcode ไว้ — apply เฉพาะ categoryKey ที่มีอยู่จริงใน DB ตอนนี้เท่านั้น
        for (CategoryGroup group : groups) {
            if (group.getCategoryKey() == null || group.getCategoryKey().isBlank()) {
                continue;
            }
            List<String> synonyms = CATEGORY_SYNONYMS.get(group.getCategoryKey());
            if (synonyms == null) {
                continue;
            }
            for (String synonym : synonyms) {
                if (normalizedMessage.contains(normalizeThai(synonym.toLowerCase(Locale.ROOT)))) {
                    return group.getCategoryKey();
                }
            }
        }

        return null;
    }

    private String normalizeThai(String s) {
        return THAI_TONE_MARKS.matcher(s).replaceAll("");
    }

    /** ไม่ผูกกับหมวดที่ match ได้ — เทียบกับแบรนด์ทั้งหมดที่มีจริงในระบบ ทำงานได้แม้ extractCategory() คืน null */
    private String extractBrand(String lowerMessage) {
        return productRepository.findAllDistinctBrands().stream()
                .filter(b -> b != null && !b.isBlank())
                .filter(b -> lowerMessage.contains(b.toLowerCase(Locale.ROOT)))
                .findFirst()
                .orElse(null);
    }
}
