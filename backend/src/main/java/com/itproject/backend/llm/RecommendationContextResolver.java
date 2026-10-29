package com.itproject.backend.llm;

import com.itproject.backend.dto.RecommendationCriteria;
import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.llm.RecommendationQueryParser.ParsedQuery;
import com.itproject.backend.llm.RecommendationQueryParser.Persona;
import com.itproject.backend.llm.RecommendationQueryParser.PriceTier;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.service.CategoryPriceRangeCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * รวมเงื่อนไขของข้อความใหม่กับเงื่อนไขที่ใช้ค้นในข้อความก่อนหน้า (context ที่หน้าแชทส่งกลับมา) — rule-based ล้วน ไม่ใช้ LLM
 * กติกา:
 * - ข้อความใหม่ระบุหมวดเอง = เริ่มหัวข้อใหม่ ใช้เงื่อนไขของข้อความใหม่อย่างเดียว (งบหูฟังไม่ควรติดไปถึงโน้ตบุ๊ค)
 * - ไม่ระบุหมวด -> ใช้หมวดเดิม, ช่วงราคา/แบรนด์ที่ข้อความใหม่ระบุชนะของเดิม ส่วนที่ไม่ระบุสืบทอดของเดิม
 * - ช่วงราคานับเป็นเงื่อนไขเดียว (min+max ไปด้วยกัน) ไม่งั้น "งบ 3000-5000" ตามด้วย "ไม่เกิน 2000" ได้ min > max
 * - persona: ข้อความใหม่ระบุ = แทนที่ของเดิม, ไม่ระบุ = ใช้ของเดิม (ระบุหมวดใหม่ = หัวข้อใหม่ ใช้ persona ของข้อความใหม่เท่านั้น)
 * context มาจาก client จึงตรวจกับข้อมูลจริงทุกครั้ง ผิดแม้แต่ฟิลด์เดียว = ทิ้งทั้งก้อน (ถือว่าเริ่มคุยใหม่ ไม่เดาว่าฟิลด์ไหนถูก)
 */
@Component
public class RecommendationContextResolver {

    private static final Logger log = LoggerFactory.getLogger(RecommendationContextResolver.class);

    // เพดานกันค่าหลุดโลกจาก client — สินค้าแพงสุดที่แนะนำได้อยู่หลักแสน (LED Wall หลักล้านถูก exclude ไปแล้ว)
    static final BigDecimal MAX_REASONABLE_PRICE = new BigDecimal("10000000");

    /** @param inheritedFromContext true เมื่อใช้หมวด/แบรนด์จากข้อความก่อนหน้า — ใช้แจ้งผู้ใช้ว่าค้นต่อจากเงื่อนไขเดิม */
    public record Resolved(ParsedQuery query, boolean inheritedFromContext) {
    }

    private final CategoryGroupRepository categoryGroupRepository;
    private final ProductRepository productRepository;
    private final CategoryPriceRangeCache priceRangeCache;

    public RecommendationContextResolver(CategoryGroupRepository categoryGroupRepository,
                                         ProductRepository productRepository,
                                         CategoryPriceRangeCache priceRangeCache) {
        this.categoryGroupRepository = categoryGroupRepository;
        this.productRepository = productRepository;
        this.priceRangeCache = priceRangeCache;
    }

    public Resolved resolve(ParsedQuery parsed, RecommendationCriteria rawContext) {
        Optional<RecommendationCriteria> context = validate(rawContext);
        if (context.isEmpty() || parsed.category() != null) {
            return new Resolved(parsed, false);
        }
        RecommendationCriteria ctx = context.get();
        String category = ctx.category();

        BigDecimal min;
        BigDecimal max;
        if (parsed.priceTier() != PriceTier.NONE) {
            // ข้อความนี้ไม่มีหมวด parser จึงคำนวณ percentile ไม่ได้ — คิดใหม่จากหมวดที่สืบทอดมา (ไม่มีข้อมูลก็แค่เรียงตาม tier)
            Optional<CategoryPriceRangeCache.PriceBounds> bounds = priceRangeCache.boundsFor(category);
            min = parsed.priceTier() == PriceTier.PREMIUM ? bounds.map(CategoryPriceRangeCache.PriceBounds::premiumMin).orElse(null) : null;
            max = parsed.priceTier() == PriceTier.BUDGET ? bounds.map(CategoryPriceRangeCache.PriceBounds::budgetMax).orElse(null) : null;
        } else if (parsed.minPrice() != null || parsed.maxPrice() != null) {
            min = parsed.minPrice();
            max = parsed.maxPrice();
        } else {
            min = ctx.minPrice();
            max = ctx.maxPrice();
        }
        // ขอแบรนด์ที่ร้านไม่มี (เช่น Apple) = ไม่เอาแบรนด์เดิมแล้ว ไม่งั้นแจ้งว่า "แสดงแบรนด์อื่นแทน" แต่ยังกรองแบรนด์เก่าอยู่
        String brand = parsed.brand() != null ? parsed.brand()
                : parsed.unknownBrand() != null ? null : ctx.brand();
        // persona ใหม่แทนที่ของเดิม, ไม่ระบุก็ใช้ของเดิม (ผ่าน validate แล้วจึงแปลงได้แน่นอน)
        Persona persona = parsed.persona() != Persona.NONE ? parsed.persona()
                : ctx.persona() != null ? Persona.valueOf(ctx.persona()) : Persona.NONE;

        // คุณสมบัติใหม่แทนที่ของเดิม, ไม่ระบุก็ใช้ของเดิม ("หูฟังเกมมิ่ง" -> "งบไม่เกิน 2000" ยังจัดอันดับตามเกมมิ่ง)
        List<ProductFeature> features = !parsed.features().isEmpty() ? parsed.features() : featuresOf(ctx);

        ParsedQuery merged = new ParsedQuery(category, min, max, brand, false, parsed.unknownBrand(),
                parsed.requestedQuantity(), parsed.priceTier(), parsed.priceTierTerm(), persona,
                parsed.unsupportedFeatures(), parsed.relativePrice(), parsed.conflictingPersonas(),
                parsed.conflictingBrands(), features, parsed.hasUnknownWords(), parsed.specs());
        return new Resolved(merged, true);
    }

    /** ไม่ log ค่าที่ client ส่งมา (อาจเป็นข้อความอะไรก็ได้) — log แค่ว่าตรวจข้อไหนไม่ผ่าน */
    Optional<RecommendationCriteria> validate(RecommendationCriteria ctx) {
        if (ctx == null) {
            return Optional.empty();
        }
        if (ctx.category() == null && ctx.brand() == null) {
            // ไม่มีหมวดหรือแบรนด์ = ไม่มีหัวข้อให้คุยต่อ (งบลอย ๆ อย่างเดียวต่อไม่ได้ ต้องถามประเภทสินค้า)
            return Optional.empty();
        }
        if (ctx.category() != null && !isKnownCategoryKey(ctx.category())) {
            log.warn("Ignoring recommend context: category is not a known category key");
            return Optional.empty();
        }
        if (ctx.brand() != null && !isCatalogBrand(ctx.brand())) {
            log.warn("Ignoring recommend context: brand is not in the catalog");
            return Optional.empty();
        }
        if (!isReasonablePrice(ctx.minPrice()) || !isReasonablePrice(ctx.maxPrice())
                || (ctx.minPrice() != null && ctx.maxPrice() != null && ctx.minPrice().compareTo(ctx.maxPrice()) > 0)) {
            log.warn("Ignoring recommend context: price range is out of bounds");
            return Optional.empty();
        }
        if (ctx.persona() != null && !isKnownPersona(ctx.persona())) {
            log.warn("Ignoring recommend context: persona is not a known persona");
            return Optional.empty();
        }
        return Optional.of(ctx);
    }

    /** คุณสมบัติจาก context — ชื่อที่ไม่อยู่ในพจนานุกรมทิ้งไปเงียบ ๆ (ค่ามาจาก client) */
    static List<ProductFeature> featuresOf(RecommendationCriteria ctx) {
        if (ctx.features() == null) {
            return List.of();
        }
        return ctx.features().stream().map(ProductFeature::fromKey).flatMap(Optional::stream).distinct().toList();
    }

    /** ต้องตรงชื่อ enum ทุกตัวอักษร และไม่ใช่ NONE (ไม่มี persona = null) */
    private static boolean isKnownPersona(String name) {
        return Arrays.stream(Persona.values())
                .anyMatch(p -> p != Persona.NONE && p.name().equals(name));
    }

    private boolean isKnownCategoryKey(String key) {
        return categoryGroupRepository.findAllByOrderBySortOrderAsc().stream()
                .map(CategoryGroup::getCategoryKey)
                .anyMatch(key::equals);
    }

    private boolean isCatalogBrand(String brand) {
        return BrandDictionary.isRealBrand(brand) && productRepository.findAllDistinctBrands().contains(brand);
    }

    private static boolean isReasonablePrice(BigDecimal price) {
        return price == null || (price.signum() >= 0 && price.compareTo(MAX_REASONABLE_PRICE) <= 0);
    }
}
