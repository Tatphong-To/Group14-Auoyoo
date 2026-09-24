package com.itproject.backend.service;

import com.itproject.backend.dto.CompareExplanationResponse;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.entity.Favorite;
import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.ProductNotFoundException;
import com.itproject.backend.llm.ComparisonLlmPayload;
import com.itproject.backend.llm.LlmNarrationService;
import com.itproject.backend.llm.LlmProductFact;
import com.itproject.backend.llm.RecommendationLlmPayload;
import com.itproject.backend.llm.RecommendationQueryParser;
import com.itproject.backend.repository.FavoriteRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Rule engine ของฟีเจอร์ AI แนะนำสินค้า — เลือกสินค้าจริงจาก DB ก่อนเสมอ แล้วค่อยส่งให้ LlmNarrationService เรียบเรียงเป็นภาษาไทย
 * LLM ไม่มีสิทธิ์เลือกสินค้าหรือ query ฐานข้อมูลเอง
 */
@Service
public class RecommendationService {

    private static final int CANDIDATE_LIMIT = 5;

    private final ProductService productService;
    private final ProductRepository productRepository;
    private final FavoriteRepository favoriteRepository;
    private final UserRepository userRepository;
    private final RecommendationQueryParser queryParser;
    private final LlmNarrationService narrationService;

    public RecommendationService(ProductService productService,
                                  ProductRepository productRepository,
                                  FavoriteRepository favoriteRepository,
                                  UserRepository userRepository,
                                  RecommendationQueryParser queryParser,
                                  LlmNarrationService narrationService) {
        this.productService = productService;
        this.productRepository = productRepository;
        this.favoriteRepository = favoriteRepository;
        this.userRepository = userRepository;
        this.queryParser = queryParser;
        this.narrationService = narrationService;
    }

    /** Mode 1 — ผู้ใช้พิมพ์ความต้องการเอง */
    public RecommendationResponse query(String message) {
        RecommendationQueryParser.ParsedQuery parsed = queryParser.parse(message);
        if (parsed.unsupportedCategory()) {
            return new RecommendationResponse(false, null,
                    "ขออภัย ตอนนี้ยังไม่มีสินค้าประเภทนี้ในระบบ", null, List.of());
        }
        if (!parsed.isUnderstood()) {
            return new RecommendationResponse(false, null,
                    "ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า", null, List.of());
        }

        List<String> brandFilter = parsed.brand() == null ? null : List.of(parsed.brand());
        Page<ProductResponse> page = productService.getProducts(
                parsed.category(), brandFilter, parsed.minPrice(), parsed.maxPrice(), null,
                PageRequest.of(0, CANDIDATE_LIMIT));
        List<ProductResponse> candidates = page.getContent();

        String reason = buildQueryReason(parsed);
        String narration = narrationService.explainRecommendation(new RecommendationLlmPayload(
                reason,
                new RecommendationLlmPayload.Criteria(parsed.category(), parsed.maxPrice()),
                toFacts(candidates)));

        // ข้อความคงที่จากโค้ด (ไม่ให้ LLM เขียน) — แจ้งตรง ๆ ว่าไม่ได้กรองตามแบรนด์ที่ขอ
        String notice = parsed.unknownBrand() == null ? null
                : "ไม่พบแบรนด์ " + parsed.unknownBrand() + " ในระบบ จึงแสดงสินค้าแบรนด์อื่นให้แทน";
        return new RecommendationResponse(true, reason, notice, narration, candidates);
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
                    .findByCategoryInAndIdNotIn(favoritedCategories, excludeIds, PageRequest.of(0, CANDIDATE_LIMIT))
                    .stream().map(this::toResponse).toList();
            reason = "จากหมวดที่คุณถูกใจ";
        } else {
            candidates = productRepository
                    .findAllByOrderByCreatedAtDesc(PageRequest.of(0, CANDIDATE_LIMIT))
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

    private String buildQueryReason(RecommendationQueryParser.ParsedQuery parsed) {
        StringBuilder sb = new StringBuilder("หมวด ").append(parsed.category());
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
        return sb.toString();
    }

    private List<LlmProductFact> toFacts(List<ProductResponse> products) {
        return products.stream().map(LlmProductFact::from).collect(Collectors.toList());
    }

    private ProductResponse toResponse(Product p) {
        return new ProductResponse(
                p.getId(), p.getCategory(), p.getBrand(), p.getProductName(),
                p.getSpecification(), p.getPriceMin(), p.getPriceMax(),
                p.getUrl(), p.getImage(), p.getSource()
        );
    }
}
