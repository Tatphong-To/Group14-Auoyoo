package com.itproject.backend.llm;

import com.itproject.backend.dto.RecommendationCriteria;
import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.llm.RecommendationQueryParser.ParsedQuery;
import com.itproject.backend.llm.RecommendationQueryParser.Persona;
import com.itproject.backend.llm.RecommendationQueryParser.PriceTier;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.service.CategoryPriceRangeCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** กติการวมเงื่อนไขข้อความใหม่กับ context ของข้อความก่อนหน้า — การตรวจ context ที่ไม่ถูกต้องอยู่ใน RecommendationServiceTest */
class RecommendationContextResolverTest {

    private RecommendationContextResolver resolver;

    @BeforeEach
    void setUp() {
        CategoryGroupRepository categoryGroupRepository = mock(CategoryGroupRepository.class);
        ProductRepository productRepository = mock(ProductRepository.class);
        CategoryPriceRangeCache priceRangeCache = mock(CategoryPriceRangeCache.class);
        when(categoryGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(List.of(
                new CategoryGroup(1L, "อุปกรณ์ทั้งหมด", null, null, null, 1),
                new CategoryGroup(5L, "หูฟัง", null, 1L, "Headphone", 3),
                new CategoryGroup(8L, "เมาส์", null, 1L, "Mouse", 6),
                new CategoryGroup(13L, "คอมพิวเตอร์เซ็ต", null, 2L, "Computer Set,Computer / PC", 1)));
        when(productRepository.findAllDistinctBrands()).thenReturn(List.of("ASUS", "Logitech", "Unknown"));
        when(priceRangeCache.boundsFor(any())).thenReturn(Optional.empty());
        when(priceRangeCache.boundsFor("Headphone")).thenReturn(Optional.of(
                new CategoryPriceRangeCache.PriceBounds(new BigDecimal("890"), new BigDecimal("2990"))));
        resolver = new RecommendationContextResolver(categoryGroupRepository, productRepository, priceRangeCache);
    }

    private static ParsedQuery query(String category, BigDecimal min, BigDecimal max, String brand) {
        return new ParsedQuery(category, min, max, brand, false, null);
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    @Test
    void noContext_returnsMessageConditionsUnchanged() {
        ParsedQuery parsed = query(null, null, bd("2000"), null);

        RecommendationContextResolver.Resolved resolved = resolver.resolve(parsed, null);

        assertThat(resolved.query()).isSameAs(parsed);
        assertThat(resolved.inheritedFromContext()).isFalse();
    }

    @Test
    void messageWithoutCategory_inheritsCategoryPriceAndBrand() {
        ParsedQuery parsed = new ParsedQuery(null, null, null, null, false, null, 3, PriceTier.NONE, null,
                Persona.NONE, List.of("ไร้สาย/บลูทูธ"), false);

        RecommendationContextResolver.Resolved resolved = resolver.resolve(parsed,
                new RecommendationCriteria("Headphone", bd("500"), bd("2000"), "Logitech"));

        ParsedQuery q = resolved.query();
        assertThat(resolved.inheritedFromContext()).isTrue();
        assertThat(q.category()).isEqualTo("Headphone");
        assertThat(q.minPrice()).isEqualByComparingTo("500");
        assertThat(q.maxPrice()).isEqualByComparingTo("2000");
        assertThat(q.brand()).isEqualTo("Logitech");
        // ส่วนที่เป็นของข้อความนี้เท่านั้น ยังอยู่ครบ
        assertThat(q.requestedQuantity()).isEqualTo(3);
        assertThat(q.unsupportedFeatures()).containsExactly("ไร้สาย/บลูทูธ");
    }

    @Test
    void explicitCategory_startsNewTopic_withoutCarryingOldBudgetOrBrand() {
        ParsedQuery parsed = query("Mouse", null, null, null);

        RecommendationContextResolver.Resolved resolved = resolver.resolve(parsed,
                new RecommendationCriteria("Headphone", null, bd("2000"), "Logitech"));

        assertThat(resolved.query()).isSameAs(parsed);
        assertThat(resolved.inheritedFromContext()).isFalse();
    }

    // ช่วงราคาเป็นเงื่อนไขเดียว — ไม่เอา min เดิม 3000 มาคู่กับ max ใหม่ 2000
    @Test
    void newPrice_replacesWholeOldPriceRange() {
        ParsedQuery q = resolver.resolve(query(null, null, bd("2000"), null),
                new RecommendationCriteria("Headphone", bd("3000"), bd("5000"), null)).query();

        assertThat(q.minPrice()).isNull();
        assertThat(q.maxPrice()).isEqualByComparingTo("2000");
    }

    @Test
    void newBrand_overridesOldBrand() {
        ParsedQuery q = resolver.resolve(query(null, null, null, "ASUS"),
                new RecommendationCriteria("Headphone", null, null, "Logitech")).query();

        assertThat(q.brand()).isEqualTo("ASUS");
        assertThat(q.category()).isEqualTo("Headphone");
    }

    @Test
    void unknownBrandRequested_dropsOldBrand_soNoticeAboutOtherBrandsIsTrue() {
        ParsedQuery parsed = new ParsedQuery(null, null, null, null, false, "Apple");

        ParsedQuery q = resolver.resolve(parsed, new RecommendationCriteria("Headphone", null, null, "Logitech")).query();

        assertThat(q.brand()).isNull();
        assertThat(q.unknownBrand()).isEqualTo("Apple");
    }

    // "หูฟัง" -> "ขอราคานักศึกษา": parser ไม่รู้หมวดจึงคิด percentile ไม่ได้ ต้องคิดใหม่จากหมวดที่สืบทอดมา
    @Test
    void priceTier_isRecomputedForInheritedCategory() {
        ParsedQuery budget = new ParsedQuery(null, null, null, null, false, null, null, PriceTier.BUDGET, "นักศึกษา");
        ParsedQuery premium = new ParsedQuery(null, null, null, null, false, null, null, PriceTier.PREMIUM, "พรีเมียม");
        RecommendationCriteria context = new RecommendationCriteria("Headphone", null, bd("5000"), null);

        ParsedQuery b = resolver.resolve(budget, context).query();
        ParsedQuery p = resolver.resolve(premium, context).query();

        assertThat(b.minPrice()).isNull();
        assertThat(b.maxPrice()).isEqualByComparingTo("890");
        assertThat(b.priceTier()).isEqualTo(PriceTier.BUDGET);
        assertThat(p.minPrice()).isEqualByComparingTo("2990");
        assertThat(p.maxPrice()).isNull();
    }

    @Test
    void priceTier_categoryWithoutPriceData_onlySortsAndDoesNotKeepOldBudget() {
        ParsedQuery budget = new ParsedQuery(null, null, null, null, false, null, null, PriceTier.BUDGET, "ประหยัด");

        ParsedQuery q = resolver.resolve(budget, new RecommendationCriteria("Mouse", null, bd("5000"), null)).query();

        assertThat(q.category()).isEqualTo("Mouse");
        assertThat(q.minPrice()).isNull();
        assertThat(q.maxPrice()).isNull();
        assertThat(q.priceTier()).isEqualTo(PriceTier.BUDGET);
    }

    // context จาก "อยากได้ asus งบ 20000" (ไม่มีหมวด) ยังคุยต่อได้ เพราะมีแบรนด์เป็นหัวข้อ
    @Test
    void brandOnlyContext_isValid_andKeepsSearchingAllCategories() {
        RecommendationContextResolver.Resolved resolved = resolver.resolve(query(null, null, bd("10000"), null),
                new RecommendationCriteria(null, null, bd("20000"), "ASUS"));

        assertThat(resolved.inheritedFromContext()).isTrue();
        assertThat(resolved.query().category()).isNull();
        assertThat(resolved.query().brand()).isEqualTo("ASUS");
        assertThat(resolved.query().maxPrice()).isEqualByComparingTo("10000");
    }

    @Test
    void multiKeyCategoryContext_isAccepted() {
        ParsedQuery q = resolver.resolve(query(null, null, bd("20000"), null),
                new RecommendationCriteria("Computer Set,Computer / PC", null, null, null)).query();

        assertThat(q.category()).isEqualTo("Computer Set,Computer / PC");
    }

    // ---- persona ----

    private static ParsedQuery withPersona(String category, BigDecimal max, Persona persona) {
        return new ParsedQuery(category, null, max, null, false, null, null, PriceTier.NONE, null, persona);
    }

    @Test
    void personaOnlyMessage_keepsCategoryPriceAndBrand_andSetsPersona() {
        RecommendationContextResolver.Resolved resolved = resolver.resolve(withPersona(null, null, Persona.OFFICE_WORKER),
                new RecommendationCriteria("Headphone", null, bd("2000"), "Logitech"));

        ParsedQuery q = resolved.query();
        assertThat(resolved.inheritedFromContext()).isTrue();
        assertThat(q.category()).isEqualTo("Headphone");
        assertThat(q.maxPrice()).isEqualByComparingTo("2000");
        assertThat(q.brand()).isEqualTo("Logitech");
        assertThat(q.persona()).isEqualTo(Persona.OFFICE_WORKER);
    }

    @Test
    void newPersona_replacesOldPersona() {
        ParsedQuery q = resolver.resolve(withPersona(null, null, Persona.VIDEO_EDITOR),
                new RecommendationCriteria("Headphone", null, null, null, "PROGRAMMER")).query();

        assertThat(q.persona()).isEqualTo(Persona.VIDEO_EDITOR);
    }

    @Test
    void messageWithoutPersona_inheritsPersona() {
        ParsedQuery q = resolver.resolve(withPersona(null, bd("40000"), Persona.NONE),
                new RecommendationCriteria("Headphone", null, bd("30000"), null, "VIDEO_EDITOR")).query();

        assertThat(q.persona()).isEqualTo(Persona.VIDEO_EDITOR);
        assertThat(q.maxPrice()).isEqualByComparingTo("40000");
    }

    // หมวดใหม่ = หัวข้อใหม่: ไม่พก persona เดิมไป ใช้แค่ persona ของข้อความใหม่ (ถ้ามี)
    @Test
    void newCategory_doesNotCarryOldPersona() {
        RecommendationCriteria context = new RecommendationCriteria("Headphone", null, null, null, "OFFICE_WORKER");

        assertThat(resolver.resolve(withPersona("Mouse", null, Persona.NONE), context).query().persona())
                .isEqualTo(Persona.NONE);
        assertThat(resolver.resolve(withPersona("Mouse", null, Persona.PROGRAMMER), context).query().persona())
                .isEqualTo(Persona.PROGRAMMER);
    }

    @Test
    void personaInContext_isValidatedAsExactEnumNameExceptNone() {
        for (String persona : List.of("OFFICE_WORKER", "PROGRAMMER", "VIDEO_EDITOR", "INFLUENCER")) {
            assertThat(resolver.validate(new RecommendationCriteria("Headphone", null, null, null, persona)))
                    .as(persona).isPresent();
        }
        for (String persona : List.of("NONE", "HACKER", "programmer", "", " PROGRAMMER")) {
            assertThat(resolver.validate(new RecommendationCriteria("Headphone", null, null, null, persona)))
                    .as("\"%s\"", persona).isEmpty();
        }
    }

    @Test
    void contextIsValidatedAgainstRealData() {
        assertThat(resolver.validate(new RecommendationCriteria("Headphone", bd("0"), bd("2000"), "Logitech"))).isPresent();
        assertThat(resolver.validate(new RecommendationCriteria("headphone", null, null, null))).isEmpty(); // ต้องตรง key
        assertThat(resolver.validate(new RecommendationCriteria("Computer Set", null, null, null))).isEmpty(); // ครึ่ง key
        assertThat(resolver.validate(new RecommendationCriteria("Headphone", null, bd("10000001"), null))).isEmpty();
        assertThat(resolver.validate(new RecommendationCriteria(null, null, null, null))).isEmpty();
    }
}
