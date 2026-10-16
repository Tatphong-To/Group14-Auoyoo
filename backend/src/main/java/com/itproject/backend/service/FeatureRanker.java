package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.llm.ProductFeature;
import com.itproject.backend.llm.RecommendationQueryParser.Persona;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * จัดอันดับสินค้าที่ผ่านตัวกรอง (หมวด/งบ/แบรนด์) ตามคุณสมบัติที่ผู้ใช้ขอ — คะแนนมาจากชื่อ + สเปกใน DB เท่านั้น (ProductFeature.match)
 *
 * ลำดับ: คะแนนคุณสมบัติ > เกณฑ์ persona (โปรแกรมเมอร์/นักตัดต่อ: RAM/การ์ดจอ) > ราคาใกล้งบ > ลำดับเดิมของ pool
 *  - คะแนนคุณสมบัติ = ผลรวม match ของทุกคุณสมบัติที่ขอ (1.0 ชื่อ/หัวข้อสเปก, 0.6 คำบรรยาย)
 *  - ราคาใกล้งบ (มีงบสูงสุดเท่านั้น): ราคา 60–100% ของงบได้เต็ม 0.3, ต่ำกว่านั้นลดลงตามสัดส่วน — ไม่ให้ได้แต่ของถูกสุด
 * ไม่ตัดสินค้าที่ไม่ตรงทิ้ง (เติมจากหมวดเดียวกัน) ยกเว้น "ไร้สาย"/"บลูทูธ": มีสินค้าตรงอย่างน้อย 5 ชิ้น -> ไม่เอาตัวที่ไม่ตรงมาเติม
 */
public final class FeatureRanker {

    static final double BUDGET_BONUS = 0.3;
    static final double BUDGET_SWEET_SPOT = 0.6;
    /** "ไร้สาย"/"บลูทูธ" ตรงอย่างน้อยเท่านี้ = ตัดสินค้าที่ไม่ตรงออก (ไม่เอาแบบมีสายมาเติม) */
    static final int STRICT_MIN_MATCHES = 5;
    static final Set<ProductFeature> STRICT_FEATURES = EnumSet.of(ProductFeature.WIRELESS, ProductFeature.BLUETOOTH);

    /** สินค้าหนึ่งชิ้นพร้อมคะแนน — matched = คุณสมบัติที่ขอและสินค้านี้ตรง (โค้ดคำนวณ ไม่ใช่ AI) */
    public record Ranked(ProductResponse product, double featureScore, List<ProductFeature> matched,
                         int personaMet, double personaCloseness, double budgetBonus) {
    }

    /** ผลจัดอันดับ: ranked = เรียงแล้วทั้งหมด, matchCounts = จำนวนสินค้าใน pool ที่ตรงแต่ละคุณสมบัติ (ไว้แจ้ง "ไม่มีข้อมูล") */
    public record Result(List<Ranked> ranked, Map<ProductFeature, Integer> matchCounts) {
    }

    private FeatureRanker() {
    }

    public static Result rank(List<ProductResponse> pool, List<ProductFeature> features, BigDecimal maxPrice, Persona persona) {
        List<Ranked> all = new ArrayList<>();
        Map<ProductFeature, Integer> counts = new LinkedHashMap<>();
        features.forEach(f -> counts.put(f, 0));
        for (ProductResponse p : pool) {
            double score = 0;
            List<ProductFeature> matched = new ArrayList<>();
            for (ProductFeature f : features) {
                double m = f.match(p);
                if (m > 0) {
                    score += m;
                    matched.add(f);
                    counts.merge(f, 1, Integer::sum);
                }
            }
            int met = persona == null || persona == Persona.NONE ? 0 : RecommendationService.personaScore(p, persona);
            double closeness = persona == null || persona == Persona.NONE ? 0 : RecommendationService.personaCloseness(p, persona);
            all.add(new Ranked(p, score, List.copyOf(matched), met, closeness, budgetBonus(p, maxPrice)));
        }
        // "ไร้สาย"/"บลูทูธ": มีของตรงพอ -> ตัดตัวที่ไม่ตรงทิ้ง (ส่วนใหญ่คือแบบมีสาย)
        for (ProductFeature f : STRICT_FEATURES) {
            if (features.contains(f) && counts.getOrDefault(f, 0) >= STRICT_MIN_MATCHES) {
                all.removeIf(r -> !r.matched().contains(f));
            }
        }
        all.sort(Comparator.comparingDouble(Ranked::featureScore).reversed()
                .thenComparing(Comparator.comparingInt(Ranked::personaMet).reversed())
                .thenComparing(Comparator.comparingDouble(Ranked::budgetBonus).reversed())
                .thenComparing(Comparator.comparingDouble(Ranked::personaCloseness).reversed()));
        // เท่ากันทุกข้อ = คงลำดับของ pool (id หรือราคาตามคำว่า "ประหยัด"/"พรีเมียม") — List.sort เป็น stable sort
        return new Result(all, counts);
    }

    /** ราคาเทียบงบสูงสุด: 60–100% = 0.3 เต็ม, ต่ำกว่า 60% ลดลงเป็นเส้นตรงถึง 0; ไม่มีงบ/ไม่มีราคา = 0 */
    static double budgetBonus(ProductResponse p, BigDecimal maxPrice) {
        BigDecimal price = p.getPriceMax() != null ? p.getPriceMax() : p.getPriceMin();
        if (maxPrice == null || maxPrice.signum() <= 0 || price == null) {
            return 0;
        }
        double ratio = price.doubleValue() / maxPrice.doubleValue();
        if (ratio > 1) {
            return 0;
        }
        return ratio >= BUDGET_SWEET_SPOT ? BUDGET_BONUS : BUDGET_BONUS * ratio / BUDGET_SWEET_SPOT;
    }
}
