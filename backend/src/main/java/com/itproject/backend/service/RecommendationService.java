package com.itproject.backend.service;

import com.itproject.backend.dto.CompareExplanationResponse;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.dto.RecommendationCriteria;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.entity.Favorite;
import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.ProductNotFoundException;
import com.itproject.backend.llm.ComparisonLlmPayload;
import com.itproject.backend.llm.FeatureFallback;
import com.itproject.backend.llm.LlmNarrationService;
import com.itproject.backend.llm.LlmProductFact;
import com.itproject.backend.llm.ProductFeature;
import com.itproject.backend.llm.RecommendationContextResolver;
import com.itproject.backend.llm.RecommendationLlmPayload;
import com.itproject.backend.llm.RecommendationQueryParser;
import com.itproject.backend.llm.RecommendationQueryParser.Persona;
import com.itproject.backend.llm.RecommendationQueryParser.PriceTier;
import com.itproject.backend.repository.FavoriteRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Rule engine ของฟีเจอร์ AI แนะนำสินค้า — เลือกสินค้าจริงจาก DB ก่อนเสมอ แล้วค่อยส่งให้ LlmNarrationService เรียบเรียงเป็นภาษาไทย
 * LLM ไม่มีสิทธิ์เลือกสินค้าหรือ query ฐานข้อมูลเอง
 */
@Service
public class RecommendationService {

    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);

    private static final int CANDIDATE_LIMIT = 5;
    // จำนวนสินค้าที่ดึงมาจัดลำดับตามอาชีพ — หมวดใหญ่สุด (Computer Hardware) มี ~1,800 ชิ้น ดึงตามลำดับราคา/id ของเดิม
    private static final int PERSONA_POOL_SIZE = 1000;
    // จำนวนสินค้าที่ดึงมาให้คะแนนตามคุณสมบัติ/ราคาใกล้งบ — มากกว่าหมวดใหญ่สุด จึงได้ทุกชิ้นที่ผ่านตัวกรอง
    private static final int RANK_POOL_SIZE = 3000;
    // หมวด (categoryKey) ที่มีสเปก RAM/การ์ดจอให้จัดลำดับตามอาชีพได้
    private static final Set<String> SPEC_CATEGORIES = Set.of("Notebook", "Computer Set,Computer / PC", "Computer Hardware");
    // persona ที่มีเกณฑ์จัดลำดับจากข้อมูลจริง (RAM/การ์ดจอ) — คนทำงาน/influencer ยังไม่มีข้อมูลสเปคที่ใช้ได้ (น้ำหนัก/แบต/กล้อง ไม่มีใน DB)
    private static final Set<Persona> RANKED_PERSONAS = Set.of(Persona.PROGRAMMER, Persona.VIDEO_EDITOR);
    private static final int VIDEO_EDITOR_MIN_GPU_TIER = 3;
    static final String NO_MATCH_NARRATION = "ไม่พบสินค้าตามเงื่อนไขที่ระบุ ลองขยายงบหรือเปลี่ยนแบรนด์/หมวดสินค้าดูครับ";
    static final String ASK_CATEGORY_MESSAGE =
            "ต้องการสินค้าประเภทไหนครับ เช่น หูฟัง เมาส์ คีย์บอร์ด จอมอนิเตอร์ หรือโน้ตบุ๊ค พิมพ์ประเภทสินค้าพร้อมงบได้เลย";
    static final String RELATIVE_PRICE_MESSAGE =
            "ตอนนี้ยังปรับราคาเทียบกับผลก่อนหน้าให้ไม่ได้ครับ กรุณาระบุงบเป็นตัวเลข เช่น \"งบไม่เกิน 1500\"";

    private final ProductService productService;
    private final ProductRepository productRepository;
    private final FavoriteRepository favoriteRepository;
    private final UserRepository userRepository;
    private final RecommendationQueryParser queryParser;
    private final LlmNarrationService narrationService;
    private final RecommendationContextResolver contextResolver;
    private final FeatureFallback featureFallback;

    public RecommendationService(ProductService productService,
                                  ProductRepository productRepository,
                                  FavoriteRepository favoriteRepository,
                                  UserRepository userRepository,
                                  RecommendationQueryParser queryParser,
                                  LlmNarrationService narrationService,
                                  RecommendationContextResolver contextResolver,
                                  FeatureFallback featureFallback) {
        this.productService = productService;
        this.productRepository = productRepository;
        this.favoriteRepository = favoriteRepository;
        this.userRepository = userRepository;
        this.queryParser = queryParser;
        this.narrationService = narrationService;
        this.contextResolver = contextResolver;
        this.featureFallback = featureFallback;
    }

    /** Mode 1 — ผู้ใช้พิมพ์ความต้องการเอง (ข้อความแรกของแชท ไม่มี context) */
    public RecommendationResponse query(String message) {
        return query(message, null);
    }

    /**
     * Mode 1 — ผู้ใช้พิมพ์ความต้องการเอง
     * @param context เงื่อนไขที่ใช้ค้นในข้อความก่อนหน้าของแชทเดียวกัน (ไม่บังคับ) — ตรวจและรวมด้วย RecommendationContextResolver
     */
    public RecommendationResponse query(String message, RecommendationCriteria context) {
        RecommendationQueryParser.ParsedQuery parsed = queryParser.parse(message);
        if (parsed.unsupportedCategory()) {
            return new RecommendationResponse(false, null,
                    "ขออภัย ตอนนี้ยังไม่มีสินค้าประเภทนี้ในระบบ", null, List.of());
        }
        if (parsed.relativePrice()) {
            return new RecommendationResponse(false, null, RELATIVE_PRICE_MESSAGE, null, List.of());
        }
        // หลาย persona ในข้อความเดียว -> ถามว่าแบบไหนหลัก ไม่เดาเอง (ไม่ส่ง criteria กลับ หน้าแชทจึงเก็บ context เดิมไว้ให้ตอบต่อได้)
        if (!parsed.conflictingPersonas().isEmpty()) {
            String names = parsed.conflictingPersonas().stream().map(RecommendationService::personaName)
                    .collect(Collectors.joining(", "));
            return new RecommendationResponse(false, null,
                    "ข้อความนี้มีหลายการใช้งาน (" + names + ") ต้องการให้แนะนำสำหรับแบบไหนเป็นหลักครับ", null, List.of());
        }
        // หลายแบรนด์ในข้อความเดียว ("asus กับ acer") -> ถามว่าแบรนด์ไหนหลัก เหมือนหลาย persona (เดิมเลือกแบรนด์แรกเงียบ ๆ)
        if (!parsed.conflictingBrands().isEmpty()) {
            return new RecommendationResponse(false, null, "ข้อความนี้มีหลายแบรนด์ ("
                    + String.join(", ", parsed.conflictingBrands()) + ") ต้องการให้แนะนำแบรนด์ไหนเป็นหลักครับ", null, List.of());
        }
        // ข้อความต้องมีอะไรให้ทำเอง — ขอคุณสมบัติที่ยังกรองไม่ได้ หรือบอก persona ("แล้วสำหรับคนทำงานล่ะ") ก็นับ
        // (ค้นต่อจาก context เดิม หรือถามประเภทสินค้าข้างล่างถ้าไม่มี context) แต่ "สวัสดี" ไม่นับ
        // ไม่งั้นทุกข้อความที่ไม่เข้าใจจะได้ผลค้นชุดเดิมซ้ำแทนที่จะบอกว่าไม่เข้าใจ
        if (!parsed.isUnderstood() && parsed.unsupportedFeatures().isEmpty() && parsed.persona() == Persona.NONE
                && parsed.features().isEmpty() && parsed.specs().isEmpty()) {
            return new RecommendationResponse(false, null,
                    "ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า", null, List.of());
        }

        RecommendationContextResolver.Resolved resolved = contextResolver.resolve(parsed, context);
        parsed = resolved.query();
        // มีแค่งบ/ระดับราคา/คุณสมบัติ แต่ไม่รู้ว่าสินค้าอะไร -> ถามกลับ ไม่ค้นทุกหมวดแล้วได้ของมั่ว ๆ (มีแบรนด์ยังค้นทุกหมวดได้)
        if (parsed.category() == null && parsed.brand() == null) {
            return new RecommendationResponse(false, null, ASK_CATEGORY_MESSAGE, null, List.of());
        }

        // กฎหาคุณสมบัติไม่เจอเลย แต่มีคำที่กฎไม่รู้จัก -> ให้ AI เลือกจากพจนานุกรม (ล้ม/นอกรายการ = ไม่มีคุณสมบัติ แชทไม่พัง)
        // มีเงื่อนไขสเปคแล้วไม่ถาม AI — เดิม "โน้ตบุ๊ค RAM เกิน 16" ถูก AI เดาเป็น "เกมมิ่ง"
        boolean aiInferred = false;
        if (parsed.features().isEmpty() && parsed.hasUnknownWords() && parsed.specs().isEmpty()) {
            List<ProductFeature> inferred = featureFallback.infer(message);
            if (!inferred.isEmpty()) {
                parsed = parsed.withFeatures(inferred);
                aiInferred = true;
            }
        }
        List<ProductFeature> features = rankingFeatures(parsed);

        List<String> brandFilter = parsed.brand() == null ? null : List.of(parsed.brand());
        int limit = parsed.requestedQuantity() != null ? parsed.requestedQuantity() : CANDIDATE_LIMIT;
        Persona persona = personaFor(parsed);
        // คะแนนราคาใกล้งบใช้เมื่อพิมพ์งบเป็นตัวเลข (คำว่า "ประหยัด"/"พรีเมียม" ยังเรียงตามราคาเหมือนเดิม)
        BigDecimal budgetForBonus = parsed.priceTier() == PriceTier.NONE ? parsed.maxPrice() : null;
        boolean scored = !features.isEmpty() || budgetForBonus != null;

        List<ProductResponse> candidates;
        FeatureRanker.Result ranking = null;
        Map<Integer, List<ProductFeature>> matchedById = new LinkedHashMap<>();
        // มีเงื่อนไขสเปค -> ดึงทุกชิ้นที่ผ่านตัวกรองหมวด/แบรนด์/งบ แล้วกรองด้วยค่าสเปคจริงก่อนจัดลำดับ
        SpecFilter.Outcome specOutcome = parsed.specs().isEmpty() ? null
                : SpecFilter.apply(productService.getRecommendableProducts(
                        parsed.category(), brandFilter, parsed.minPrice(), parsed.maxPrice(),
                        PageRequest.of(0, RANK_POOL_SIZE, sortFor(parsed.priceTier()))).getContent(), parsed.specs());
        if (scored) {
            // ดึงทุกชิ้นที่ผ่านตัวกรองมาให้คะแนนจากชื่อ + สเปก (ไม่ใช่แค่ 5 ชิ้นแรกตาม id)
            List<ProductResponse> pool = specOutcome != null ? specOutcome.matched()
                    : productService.getRecommendableProducts(
                            parsed.category(), brandFilter, parsed.minPrice(), parsed.maxPrice(),
                            PageRequest.of(0, RANK_POOL_SIZE, sortFor(parsed.priceTier()))).getContent();
            ranking = FeatureRanker.rank(pool, features, budgetForBonus, persona);
            List<FeatureRanker.Ranked> top = ranking.ranked().stream().limit(limit).toList();
            top.forEach(r -> matchedById.put(r.product().getId(), r.matched()));
            candidates = keepMatchingCriteria(top.stream().map(FeatureRanker.Ranked::product).toList(), parsed);
        } else {
            // มีอาชีพ -> ดึงสินค้าตามเงื่อนไขเดิมมาเยอะ ๆ แล้วจัดลำดับตามสเปก ไม่งั้นแค่สลับลำดับกันใน 5 ชิ้นแรก
            List<ProductResponse> pool = specOutcome != null ? specOutcome.matched()
                    : productService.getRecommendableProducts(
                            parsed.category(), brandFilter, parsed.minPrice(), parsed.maxPrice(),
                            PageRequest.of(0, persona == Persona.NONE ? limit : PERSONA_POOL_SIZE, sortFor(parsed.priceTier()))).getContent();
            candidates = keepMatchingCriteria(persona == Persona.NONE
                    ? pool.stream().limit(limit).toList()
                    : rankForPersona(pool, persona).stream().limit(limit).toList(), parsed);
        }

        String reason = buildQueryReason(parsed, persona, features);
        List<LlmProductFact> facts = toFacts(candidates);
        if (!features.isEmpty()) {
            // บอก AI ว่าแต่ละชิ้นตรงคุณสมบัติไหน — โค้ดคำนวณให้ AI แค่เรียบเรียง
            facts = new ArrayList<>();
            for (ProductResponse p : candidates) {
                facts.add(LlmProductFact.from(p).withMatchedFeatures(
                        labels(matchedById.getOrDefault(p.getId(), List.of()))));
            }
        }
        // ไม่มีสินค้าให้อธิบาย -> ตอบข้อความคงที่ ไม่เรียก LLM (เร็วกว่า 1-2 วิ และไม่ได้คำตอบแข็ง ๆ อย่าง "รายการว่างเปล่า")
        String narration = candidates.isEmpty()
                ? NO_MATCH_NARRATION
                : narrationService.explainRecommendation(new RecommendationLlmPayload(
                        reason,
                        new RecommendationLlmPayload.Criteria(parsed.category(), parsed.minPrice(), parsed.maxPrice(),
                                parsed.brand()),
                        facts,
                        features.isEmpty() ? null : labels(features)));

        // ข้อความคงที่จากโค้ด (ไม่ให้ LLM เขียน) — แจ้งตรง ๆ ว่าไม่ได้กรองตามแบรนด์ที่ขอ / ตีความคำบอกราคาเป็นช่วงไหน
        List<String> notices = new ArrayList<>();
        if (resolved.inheritedFromContext()) {
            notices.add(buildContextNotice(parsed));
        }
        if (!features.isEmpty() && !candidates.isEmpty()) {
            notices.add(buildFeatureNotice(features, candidates, matchedById, ranking, aiInferred));
        } else if (budgetForBonus != null && !candidates.isEmpty()) {
            notices.add("เรียงสินค้าที่ราคาใกล้งบ (60–100% ของงบ) ขึ้นก่อน");
        }
        if (!parsed.unsupportedFeatures().isEmpty()) {
            notices.add("ยังกรองตาม" + parsed.unsupportedFeatures().stream().map(f -> " \"" + f + "\"")
                    .collect(Collectors.joining(",")) + " ไม่ได้ จึงแสดงสินค้าตามหมวด/งบที่ระบุแทน");
        }
        if (specOutcome != null) {
            notices.addAll(buildSpecNotices(specOutcome));
        }
        if (parsed.unknownBrand() != null) {
            notices.add("ไม่พบแบรนด์ " + parsed.unknownBrand() + " ในระบบ จึงแสดงสินค้าแบรนด์อื่นให้แทน");
        }
        if (candidates.isEmpty()) {
            String mismatch = buildBrandCategoryMismatchNotice(parsed);
            if (mismatch != null) {
                notices.add(mismatch);
            }
        }
        String tierNotice = buildPriceTierNotice(parsed);
        if (tierNotice != null) {
            notices.add(tierNotice);
        }
        if (persona != Persona.NONE && !candidates.isEmpty()) {
            notices.add(buildPersonaNotice(candidates, persona));
        }
        // รับ persona ไว้แล้ว (เก็บต่อใน criteria) แต่หมวดนี้ไม่มีเกณฑ์จัดลำดับ — บอกตรง ๆ ไม่ปล่อยให้คิดว่าเลือกให้ตาม persona แล้ว
        if (parsed.persona() != Persona.NONE && persona == Persona.NONE && !features.contains(ProductFeature.OFFICE)) {
            // categoryKey เป็นภาษาอังกฤษ จึงเว้นวรรคหน้าชื่อหมวดเหมือนใน reason ("หมวด Notebook")
            notices.add("ตอนนี้ยังไม่มีเกณฑ์จัดอันดับสำหรับ" + personaName(parsed.persona()) + "ในหมวด"
                    + (parsed.category() != null ? " " + parsed.category() : "ทั้งหมด") + " จึงเรียงตามลำดับปกติ");
        }
        String notice = notices.isEmpty() ? null : String.join("\n", notices);
        RecommendationCriteria applied = new RecommendationCriteria(
                parsed.category(), parsed.minPrice(), parsed.maxPrice(), parsed.brand(),
                parsed.persona() == Persona.NONE ? null : parsed.persona().name(),
                parsed.features().isEmpty() ? null : parsed.features().stream().map(Enum::name).toList());
        return new RecommendationResponse(true, reason, notice, narration, candidates, applied);
    }

    /**
     * ด่านสุดท้ายก่อนส่งให้ LLM/หน้าเว็บ: ตัดสินค้าที่ไม่ตรงเงื่อนไขที่ rule engine สรุปไว้ทิ้ง (ปกติ query กรองให้แล้ว จึงไม่ควรเจอ)
     * เงื่อนไขเดียวกับ ProductService.buildSpecification: หมวด IN key, แบรนด์ตรง, priceMin >= min, priceMax <= max
     * มีขอบราคาแต่สินค้าไม่มีราคา = ไม่ตรง (ยืนยันไม่ได้ว่าอยู่ในงบ)
     */
    static List<ProductResponse> keepMatchingCriteria(List<ProductResponse> products,
                                                      RecommendationQueryParser.ParsedQuery criteria) {
        List<String> categories = criteria.category() == null ? null
                : Arrays.stream(criteria.category().split(",")).map(String::trim).toList();
        List<ProductResponse> kept = products.stream()
                .filter(p -> categories == null || categories.contains(p.getCategory()))
                .filter(p -> criteria.brand() == null || criteria.brand().equals(p.getBrand()))
                .filter(p -> criteria.minPrice() == null
                        || (p.getPriceMin() != null && p.getPriceMin().compareTo(criteria.minPrice()) >= 0))
                .filter(p -> criteria.maxPrice() == null
                        || (p.getPriceMax() != null && p.getPriceMax().compareTo(criteria.maxPrice()) <= 0))
                .toList();
        if (kept.size() < products.size()) {
            // log แค่ id สินค้าที่ถูกตัดกับหมวดที่ระบบสรุป (ไม่ log ข้อความผู้ใช้)
            List<Integer> dropped = products.stream().filter(p -> !kept.contains(p)).map(ProductResponse::getId).toList();
            log.warn("Dropped {} recommend candidate(s) outside the resolved criteria (category={}): ids={}",
                    dropped.size(), criteria.category(), dropped);
        }
        return kept;
    }

    /**
     * ไม่พบสินค้าเพราะแบรนด์นี้ไม่มีสินค้าในหมวดนี้เลย (ไม่ใช่แค่ไม่อยู่ในงบ) -> บอกตรง ๆ และบอกว่ามีในหมวดไหน
     * ไม่เปลี่ยนหมวดให้เอง ผลยังเป็น "ไม่พบ" ตามเดิม — ตัวอย่าง: "ลำโพง JBL" แต่ JBL ในร้านมีแค่หูฟัง
     */
    private String buildBrandCategoryMismatchNotice(RecommendationQueryParser.ParsedQuery parsed) {
        if (parsed.brand() == null || parsed.category() == null) {
            return null;
        }
        List<String> parts = Arrays.stream(parsed.category().split(",")).map(String::trim).toList();
        List<String> brandCategories = productRepository.findRecommendableCategoriesByBrand(parsed.brand());
        if (brandCategories.stream().anyMatch(parts::contains)) {
            return null; // มีสินค้าในหมวดนี้ แค่ไม่ผ่านเงื่อนไขอื่น (เช่น งบ) — ใช้ข้อความ "ไม่พบ" ปกติ
        }
        String notice = "แบรนด์ " + parsed.brand() + " ไม่มีสินค้าในหมวด " + parsed.category();
        return brandCategories.isEmpty() ? notice : notice + " (มีในหมวด: " + String.join(", ", brandCategories) + ")";
    }

    private static String buildContextNotice(RecommendationQueryParser.ParsedQuery parsed) {
        StringBuilder sb = new StringBuilder("ค้นต่อจากเงื่อนไขก่อนหน้า:");
        sb.append(parsed.category() != null ? " หมวด " + parsed.category() : " ทุกหมวด");
        if (parsed.brand() != null) {
            sb.append(" แบรนด์ ").append(parsed.brand());
        }
        return sb.append(" (ถ้าต้องการสินค้าประเภทอื่น พิมพ์ชื่อประเภทสินค้าได้เลย)").toString();
    }

    /** Mode 2 — ไม่ต้องพิมพ์อะไร แนะนำให้อัตโนมัติ */
    public RecommendationResponse auto() {
        Optional<Long> userId = currentUserIdOptional();
        List<ProductResponse> candidates;
        String reason;

        List<String> favoritedCategories = userId.map(favoriteRepository::findFavoritedCategories)
                .orElse(List.of());

        if (!favoritedCategories.isEmpty()) {
            List<Integer> favoritedProductIds = favoriteRepository.findByUserIdOrderByCreatedAtDesc(userId.get())
                    .stream().map(Favorite::getProductId).toList();
            List<Integer> excludeIds = favoritedProductIds.isEmpty() ? List.of(-1) : favoritedProductIds;

            candidates = productRepository
                    .findPricedByCategoryInAndIdNotIn(favoritedCategories, excludeIds, PageRequest.of(0, CANDIDATE_LIMIT))
                    .stream().map(this::toResponse).toList();
            reason = "จากหมวดที่คุณถูกใจ";
        } else {
            candidates = productRepository
                    .findPricedNewestFirst(PageRequest.of(0, CANDIDATE_LIMIT))
                    .stream().map(this::toResponse).toList();
            reason = "สินค้าใหม่ล่าสุด";
        }

        String narration = narrationService.explainRecommendation(
                new RecommendationLlmPayload(reason, null, toFacts(candidates)));

        return new RecommendationResponse(true, reason, null, narration, candidates);
    }

    /** Mode 3 — เปรียบเทียบสินค้าที่เลือกไว้แล้ว พร้อมคำอธิบายจาก AI */
    public CompareExplanationResponse compareExplain(List<Integer> ids) {
        List<ProductResponse> products = productService.compareProducts(ids);
        if (products.size() < ids.size()) {
            Set<Integer> found = products.stream().map(ProductResponse::getId).collect(Collectors.toSet());
            String missing = ids.stream().filter(id -> !found.contains(id)).map(String::valueOf)
                    .collect(Collectors.joining(", "));
            throw new ProductNotFoundException("ไม่พบสินค้ารหัส " + missing + " กรุณาเลือกสินค้าที่ต้องการเปรียบเทียบใหม่");
        }
        String narration = narrationService.explainComparison(new ComparisonLlmPayload(toFacts(products)));
        return new CompareExplanationResponse(narration);
    }

    // ---- helpers ----

    private Optional<Long> currentUserIdOptional() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return Optional.empty();
        }
        return userRepository.findByUsername(auth.getName()).map(User::getId);
    }

    /**
     * persona ที่ใช้จัดลำดับได้จริง: เฉพาะ PROGRAMMER/VIDEO_EDITOR ในหมวดที่มีสเปก RAM/การ์ดจอ
     * คู่อื่น (เช่น "หูฟังสำหรับโปรแกรมเมอร์", คนทำงาน, influencer) คืน NONE — query() แจ้งผู้ใช้ว่ายังไม่มีเกณฑ์
     */
    private static Persona personaFor(RecommendationQueryParser.ParsedQuery parsed) {
        // Set.of(...).contains(null) โยน NPE — ไม่มีหมวด (ค้นทุกหมวด) ก็ไม่ใช้อาชีพ
        boolean specCategory = parsed.category() != null && SPEC_CATEGORIES.contains(parsed.category());
        return specCategory && RANKED_PERSONAS.contains(parsed.persona()) ? parsed.persona() : Persona.NONE;
    }

    /** ชื่อสั้นของ persona สำหรับข้อความถึงผู้ใช้ (personaLabel = ชื่อพร้อมเกณฑ์ ใช้กับ persona ที่จัดลำดับได้เท่านั้น) */
    private static String personaName(Persona persona) {
        return switch (persona) {
            case OFFICE_WORKER -> "คนทำงาน";
            case PROGRAMMER -> "โปรแกรมเมอร์";
            case VIDEO_EDITOR -> "นักตัดต่อวิดีโอ";
            case INFLUENCER -> "Influencer/Content Creator";
            case NONE -> "";
        };
    }

    private record Scored(ProductResponse product, int criteriaMet, double closeness) {
    }

    /**
     * Soft scoring: ไม่ตัดสินค้าออก แค่ให้ตัวที่ผ่านเกณฑ์มากกว่าขึ้นก่อน
     * จำนวนเกณฑ์เท่ากัน -> ตัวที่สเปกใกล้เกณฑ์กว่าขึ้นก่อน (ตัวที่ผ่านครบมีค่าใกล้เกณฑ์เต็มเท่ากันหมด จึงคงลำดับเดิม)
     * เท่ากันทั้งคู่ -> คงลำดับเดิม (ราคา/id) เพราะ List.sort เป็น stable sort
     */
    static List<ProductResponse> rankForPersona(List<ProductResponse> products, Persona persona) {
        List<Scored> scored = new ArrayList<>();
        for (ProductResponse p : products) {
            SpecExtractor.ProductSpec spec = SpecExtractor.extract(p.getProductName(), p.getSpecification());
            scored.add(new Scored(p, criteriaMet(spec, persona), closeness(spec, persona)));
        }
        scored.sort(Comparator.comparingInt(Scored::criteriaMet).thenComparingDouble(Scored::closeness).reversed());
        return scored.stream().map(Scored::product).toList();
    }

    /** ใกล้เกณฑ์ของอาชีพแค่ไหน (ใช้เรียงลำดับรองใน FeatureRanker) */
    static double personaCloseness(ProductResponse p, Persona persona) {
        return closeness(SpecExtractor.extract(p.getProductName(), p.getSpecification()), persona);
    }

    /** คุณสมบัติที่ใช้จัดอันดับ: ที่ผู้ใช้ขอ + "คนทำงาน" (persona) = คุณสมบัติ "ใช้ทำงาน" */
    static List<ProductFeature> rankingFeatures(RecommendationQueryParser.ParsedQuery parsed) {
        List<ProductFeature> out = new ArrayList<>(parsed.features());
        if (parsed.persona() == Persona.OFFICE_WORKER && !out.contains(ProductFeature.OFFICE)) {
            out.add(ProductFeature.OFFICE);
        }
        return out;
    }

    private static List<String> labels(List<ProductFeature> features) {
        return features.stream().map(ProductFeature::label).toList();
    }

    /**
     * ข้อความคงที่จากโค้ด: จัดอันดับตามคุณสมบัติไหน ตรงกี่ชิ้น — ไม่มีสินค้าในหมวด/งบนี้ที่ตรงเลย = บอกว่าไม่มีข้อมูล
     * ตีความด้วย AI สำรอง = บอกว่าตีความจากคำถาม
     */
    static String buildFeatureNotice(List<ProductFeature> features, List<ProductResponse> shown,
                                     Map<Integer, List<ProductFeature>> matchedById, FeatureRanker.Result ranking,
                                     boolean aiInferred) {
        List<String> parts = new ArrayList<>();
        List<String> noData = new ArrayList<>();
        for (ProductFeature f : features) {
            if (ranking != null && ranking.matchCounts().getOrDefault(f, 0) == 0) {
                noData.add("\"" + f.label() + "\"");
                continue;
            }
            long hit = shown.stream().filter(p -> matchedById.getOrDefault(p.getId(), List.of()).contains(f)).count();
            parts.add("\"" + f.label() + "\" ตรง " + hit + " จาก " + shown.size() + " ชิ้น");
        }
        StringBuilder sb = new StringBuilder();
        if (aiInferred) {
            sb.append("ตีความจากคำถามว่าต้องการ ").append(String.join(", ",
                    features.stream().map(f -> "\"" + f.label() + "\"").toList())).append(" (AI ช่วยตีความ) — ");
        }
        if (!parts.isEmpty()) {
            sb.append("จัดอันดับตามคุณสมบัติที่ขอ: ").append(String.join(", ", parts));
            boolean filled = shown.stream().anyMatch(p -> matchedById.getOrDefault(p.getId(), List.of()).isEmpty());
            if (filled) {
                sb.append(" (ชิ้นที่ไม่ตรงเป็นสินค้าในหมวดเดียวกันที่เติมให้ครบ)");
            }
        }
        if (!noData.isEmpty()) {
            if (!parts.isEmpty()) {
                sb.append("\n");
            }
            sb.append("ไม่มีข้อมูล ").append(String.join(", ", noData)).append(" ในสินค้าตามหมวด/งบนี้ จึงจัดอันดับโดยไม่ใช้ข้อนี้");
        }
        return sb.toString();
    }

    /** จำนวนเกณฑ์ของอาชีพที่สินค้าผ่าน: โปรแกรมเมอร์ 0-1 (RAM), นักตัดต่อ 0-2 (RAM + การ์ดจอ) */
    static int personaScore(ProductResponse p, Persona persona) {
        return criteriaMet(SpecExtractor.extract(p.getProductName(), p.getSpecification()), persona);
    }

    private static int criteriaMet(SpecExtractor.ProductSpec spec, Persona persona) {
        boolean ramOk = spec.ramGb() != null && spec.ramGb() >= minRamGb(persona);
        return switch (persona) {
            case PROGRAMMER -> ramOk ? 1 : 0;
            case VIDEO_EDITOR -> (ramOk ? 1 : 0) + (spec.gpuTier() >= VIDEO_EDITOR_MIN_GPU_TIER ? 1 : 0);
            case OFFICE_WORKER, INFLUENCER, NONE -> 0; // ไม่มีเกณฑ์ (personaFor ไม่ส่งมาถึงตรงนี้)
        };
    }

    /** ใกล้เกณฑ์แค่ไหน (แต่ละเกณฑ์ 0-1 ตัดที่ 1): RAM 8GB เทียบเกณฑ์ 16GB = 0.5, การ์ดจอระดับ 2 เทียบเกณฑ์ 3 = 0.67 */
    private static double closeness(SpecExtractor.ProductSpec spec, Persona persona) {
        double ram = spec.ramGb() == null ? 0 : Math.min(1.0, spec.ramGb() / (double) minRamGb(persona));
        return switch (persona) {
            case PROGRAMMER -> ram;
            case VIDEO_EDITOR -> ram + Math.min(1.0, spec.gpuTier() / (double) VIDEO_EDITOR_MIN_GPU_TIER);
            case OFFICE_WORKER, INFLUENCER, NONE -> 0;
        };
    }

    private static int maxPersonaScore(Persona persona) {
        return persona == Persona.VIDEO_EDITOR ? 2 : 1;
    }

    private static int minRamGb(Persona persona) {
        return persona == Persona.VIDEO_EDITOR ? 32 : 16;
    }

    private static String personaLabel(Persona persona) {
        return switch (persona) {
            case PROGRAMMER -> "โปรแกรมเมอร์ (RAM 16GB ขึ้นไป)";
            case VIDEO_EDITOR -> "นักตัดต่อวิดีโอ (RAM 32GB ขึ้นไป และการ์ดจอแยกระดับกลางขึ้นไป)";
            case OFFICE_WORKER, INFLUENCER, NONE -> "";
        };
    }

    /** บอกตรง ๆ ว่ามีกี่ชิ้นที่ผ่านเกณฑ์ครบ — ไม่ปล่อยให้ผู้ใช้คิดว่าทุกชิ้นเหมาะกับอาชีพนี้ */
    private static String buildPersonaNotice(List<ProductResponse> shown, Persona persona) {
        long fullMatch = shown.stream().filter(p -> personaScore(p, persona) == maxPersonaScore(persona)).count();
        String label = personaLabel(persona);
        if (fullMatch == 0) {
            return "ไม่พบสินค้าในเงื่อนไขนี้ที่ตรงเกณฑ์สำหรับ" + label + " จึงแสดงสินค้าที่ใกล้เคียงที่สุดแทน";
        }
        return "จัดลำดับให้สินค้าที่เหมาะกับ" + label + " ขึ้นก่อน — ตรงเกณฑ์ครบ " + fullMatch
                + " จาก " + shown.size() + " รายการที่แสดง";
    }

    private String buildQueryReason(RecommendationQueryParser.ParsedQuery parsed, Persona persona,
                                    List<ProductFeature> features) {
        // ไม่มีหมวด (เช่น "อยากได้ asus งบ 20000") = ค้นทุกหมวด
        StringBuilder sb = new StringBuilder(parsed.category() != null ? "หมวด " + parsed.category() : "ทุกหมวด");
        if (parsed.brand() != null) {
            sb.append(" แบรนด์ ").append(parsed.brand());
        }
        if (parsed.minPrice() != null && parsed.maxPrice() != null) {
            sb.append(" งบ ").append(parsed.minPrice().toPlainString())
                    .append("-").append(parsed.maxPrice().toPlainString()).append(" บาท");
        } else if (parsed.maxPrice() != null) {
            sb.append(" งบไม่เกิน ").append(parsed.maxPrice().toPlainString()).append(" บาท");
        } else if (parsed.minPrice() != null) {
            sb.append(" งบตั้งแต่ ").append(parsed.minPrice().toPlainString()).append(" บาท");
        }
        if (parsed.priceTier() != PriceTier.NONE) {
            sb.append(" (ตีความจากคำว่า \"").append(parsed.priceTierTerm()).append("\")");
        }
        if (persona != Persona.NONE) {
            sb.append(" เน้นสเปกที่เหมาะกับ").append(personaLabel(persona));
        }
        if (!features.isEmpty()) {
            sb.append(" เน้นคุณสมบัติ: ").append(String.join(", ", labels(features)));
        }
        return sb.toString();
    }

    /** ประหยัด -> ถูกไปแพง, พรีเมียม -> แพงไปถูก, ไม่ระบุ -> ตาม id ให้ผลลัพธ์คงที่ทุกครั้ง (เดิมไม่มี sort เลย ได้ตามลำดับในตาราง) */
    private static Sort sortFor(PriceTier tier) {
        return switch (tier) {
            case BUDGET -> Sort.by(Sort.Order.asc("priceMin"), Sort.Order.asc("id"));
            case PREMIUM -> Sort.by(Sort.Order.desc("priceMin"), Sort.Order.asc("id"));
            case NONE -> Sort.by("id");
        };
    }

    /** แจ้งเงื่อนไขสเปคที่ใช้กรองจริง จำนวนที่ตรง และหัวข้อที่หมวดนี้ยังอ่านค่าไม่ได้ (ข้อความคงที่ ไม่ให้ LLM เขียน) */
    static List<String> buildSpecNotices(SpecFilter.Outcome outcome) {
        List<String> out = new ArrayList<>();
        if (!outcome.applied().isEmpty()) {
            out.add("กรองตามสเปค: " + outcome.applied().stream().map(c -> c.display()).collect(Collectors.joining(", "))
                    + " — พบ " + outcome.matched().size() + " รุ่นที่ตรง"
                    + (outcome.unreadable() > 0 ? " (ไม่รวม " + outcome.unreadable() + " รุ่นที่อ่านสเปคไม่ได้)" : ""));
        }
        if (!outcome.unsupported().isEmpty()) {
            out.add("ยังกรองตาม" + outcome.unsupported().stream().map(c -> " \"" + c.label() + "\"").distinct()
                    .collect(Collectors.joining(",")) + " ในหมวดนี้ไม่ได้ (ไม่มีข้อมูลสเปคหัวข้อนี้) จึงไม่ได้ใช้เงื่อนไขนี้");
        }
        return out;
    }

    private String buildPriceTierNotice(RecommendationQueryParser.ParsedQuery parsed) {
        String term = "\"" + parsed.priceTierTerm() + "\"";
        // ช่วงราคาคิดจาก percentile ของหมวด — ไม่รู้หมวด หรือหมวดนั้นไม่มีข้อมูลราคา ก็ได้แค่เรียงลำดับ
        String noRange = parsed.category() == null
                ? "แต่ไม่ได้ระบุประเภทสินค้า"
                : "แต่ยังไม่มีข้อมูลช่วงราคาของหมวดนี้";
        return switch (parsed.priceTier()) {
            case BUDGET -> parsed.maxPrice() == null
                    ? "ตีความ " + term + " เป็นกลุ่มราคาประหยัด " + noRange + " จึงเรียงจากราคาถูกไปแพงแทน"
                    : "ตีความ " + term + " เป็นช่วงราคาไม่เกิน " + parsed.maxPrice().toPlainString()
                      + " บาท (กลุ่มราคาถูกสุด 30% ของหมวดนี้) เรียงจากราคาถูกไปแพง";
            case PREMIUM -> parsed.minPrice() == null
                    ? "ตีความ " + term + " เป็นกลุ่มราคาพรีเมียม " + noRange + " จึงเรียงจากราคาแพงไปถูกแทน"
                    : "ตีความ " + term + " เป็นช่วงราคาตั้งแต่ " + parsed.minPrice().toPlainString()
                      + " บาทขึ้นไป (กลุ่มราคาสูงสุด 30% ของหมวดนี้) เรียงจากราคาแพงไปถูก";
            case NONE -> null;
        };
    }

    private List<LlmProductFact> toFacts(List<ProductResponse> products) {
        return products.stream().map(LlmProductFact::from).collect(Collectors.toList());
    }

    private ProductResponse toResponse(Product p) {
        return ProductResponse.from(p);
    }
}
