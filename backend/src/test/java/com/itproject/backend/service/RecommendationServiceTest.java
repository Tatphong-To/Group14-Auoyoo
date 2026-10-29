package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.dto.RecommendationCriteria;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.entity.Favorite;
import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.llm.FeatureFallback;
import com.itproject.backend.llm.ProductFeature;
import com.itproject.backend.llm.LlmNarrationService;
import com.itproject.backend.llm.LlmProductFact;
import com.itproject.backend.llm.RecommendationContextResolver;
import com.itproject.backend.llm.RecommendationLlmPayload;
import com.itproject.backend.llm.RecommendationQueryParser;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.repository.FavoriteRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit test ของโหมด auto() — แยกเคส guest (สินค้าใหม่ล่าสุด) กับ user ที่ login และมี favorite (ตามหมวดที่ถูกใจ)
 * mock LLM ทั้งหมด ไม่ต้องมี Ollama
 */
@ExtendWith(MockitoExtension.class)
class RecommendationServiceTest {

    @Mock private ProductService productService;
    @Mock private ProductRepository productRepository;
    @Mock private FavoriteRepository favoriteRepository;
    @Mock private UserRepository userRepository;
    @Mock private RecommendationQueryParser queryParser;
    @Mock private LlmNarrationService narrationService;
    @Mock private CategoryGroupRepository categoryGroupRepository;
    @Mock private CategoryPriceRangeCache priceRangeCache;
    @Mock private FeatureFallback featureFallback;

    private RecommendationService service;

    @BeforeEach
    void setUp() {
        // resolver ตัวจริง (rule-based ล้วน) ต่อกับ repository ที่ mock ไว้ — ทดสอบการรวม context ผ่าน service ได้ตรง ๆ
        RecommendationContextResolver contextResolver =
                new RecommendationContextResolver(categoryGroupRepository, productRepository, priceRangeCache);
        service = new RecommendationService(productService, productRepository, favoriteRepository,
                userRepository, queryParser, narrationService, contextResolver, featureFallback);
        lenient().when(narrationService.explainRecommendation(any())).thenReturn("คำอธิบาย");
        lenient().when(categoryGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(List.of(
                new CategoryGroup(5L, "หูฟัง", null, 1L, "Headphone", 3),
                new CategoryGroup(8L, "เมาส์", null, 1L, "Mouse", 6),
                new CategoryGroup(10L, "โน้ตบุ๊ค", null, 1L, "Notebook", 8),
                new CategoryGroup(13L, "คอมพิวเตอร์เซ็ต", null, 2L, "Computer Set,Computer / PC", 1)));
        lenient().when(productRepository.findAllDistinctBrands()).thenReturn(List.of("ASUS", "Logitech", "Unknown"));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void auto_guest_returnsNewestProducts() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        when(userRepository.findByUsername("anonymousUser")).thenReturn(Optional.empty());
        when(productRepository.findPricedNewestFirst(any(Pageable.class)))
                .thenReturn(List.of(product(1, "Notebook")));

        RecommendationResponse res = service.auto();

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getReason()).isEqualTo("สินค้าใหม่ล่าสุด");
        assertThat(res.getProducts()).extracting("id").containsExactly(1);
        verify(productRepository, never()).findPricedByCategoryInAndIdNotIn(anyList(), anyList(), any());
    }

    @Test
    void auto_loggedInWithFavorites_usesFavoritedCategoriesAndExcludesFavorites() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "alice", null, AuthorityUtils.NO_AUTHORITIES));
        User alice = new User();
        alice.setId(7L);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(favoriteRepository.findFavoritedCategories(7L)).thenReturn(List.of("Mouse"));
        when(favoriteRepository.findByUserIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(new Favorite(7L, 10)));
        when(productRepository.findPricedByCategoryInAndIdNotIn(eq(List.of("Mouse")), eq(List.of(10)), any(Pageable.class)))
                .thenReturn(List.of(product(11, "Mouse")));

        RecommendationResponse res = service.auto();

        assertThat(res.getReason()).isEqualTo("จากหมวดที่คุณถูกใจ");
        assertThat(res.getProducts()).extracting("id").containsExactly(11);
        verify(productRepository, never()).findPricedNewestFirst(any());
    }

    @Test
    void query_unsupportedProductType_answersPolitelyWithoutCallingLlm() {
        when(queryParser.parse("แผ่นรองเมาส์ งบ 300")).thenReturn(
                new RecommendationQueryParser.ParsedQuery(null, null, new java.math.BigDecimal("300"), null, true, null));

        RecommendationResponse res = service.query("แผ่นรองเมาส์ งบ 300");

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo("ขออภัย ตอนนี้ยังไม่มีสินค้าประเภทนี้ในระบบ");
        assertThat(res.getProducts()).isEmpty();
        verifyNoInteractions(narrationService, productService);
    }

    @Test
    void query_unknownBrand_addsFixedNoticeAndDoesNotFilterByBrand() {
        when(queryParser.parse("โน้ตบุ๊ค Apple")).thenReturn(
                new RecommendationQueryParser.ParsedQuery("Notebook", null, null, null, false, "Apple"));
        when(productService.getRecommendableProducts(eq("Notebook"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(
                        new com.itproject.backend.dto.ProductResponse(3, "Notebook", "ASUS", "P3", "", null, null, null, null, null))));

        RecommendationResponse res = service.query("โน้ตบุ๊ค Apple");

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getMessage()).isEqualTo("ไม่พบแบรนด์ Apple ในระบบ จึงแสดงสินค้าแบรนด์อื่นให้แทน");
        assertThat(res.getNarration()).isEqualTo("คำอธิบาย");
    }

    @Test
    void query_brandAndBudgetWithoutCategory_searchesAllCategoriesAndCallsLlm() {
        when(queryParser.parse("อยากได้ asus งบ 20000")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                null, null, new java.math.BigDecimal("20000"), "ASUS", false, null));
        when(productService.getRecommendableProducts(isNull(), eq(List.of("ASUS")), isNull(),
                eq(new java.math.BigDecimal("20000")), any(Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(
                        // ต้องมีราคาในงบ — ด่านตรวจก่อนส่ง LLM ตัดสินค้าที่ยืนยันไม่ได้ว่าอยู่ในงบทิ้ง
                        new com.itproject.backend.dto.ProductResponse(5, "Mouse", "ASUS", "ASUS TUF M3", "",
                                new BigDecimal("590"), new BigDecimal("590"), null, null, null))));

        RecommendationResponse res = service.query("อยากได้ asus งบ 20000");

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getReason()).isEqualTo("ทุกหมวด แบรนด์ ASUS งบไม่เกิน 20000 บาท");
        assertThat(res.getNarration()).isEqualTo("คำอธิบาย");
        assertThat(res.getProducts()).extracting("id").containsExactly(5);
        verify(narrationService).explainRecommendation(any());
        // ต้องใช้ query ที่กรองเฉพาะสินค้ามีราคา ไม่ใช่ getProducts ของหน้าดูสินค้าทั่วไป
        verify(productService, never()).getProducts(any(), any(), any(), any(), any(), any());
    }

    @Test
    void query_noMatchingProducts_answersFixedTextWithoutLlm_andKeepsNotices() {
        when(queryParser.parse("โน้ตบุ๊ค Apple งบ 100")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                "Notebook", null, new java.math.BigDecimal("100"), null, false, "Apple"));
        when(productService.getRecommendableProducts(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of()));

        RecommendationResponse res = service.query("โน้ตบุ๊ค Apple งบ 100");

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getProducts()).isEmpty();
        assertThat(res.getNarration()).isEqualTo("ไม่พบสินค้าตามเงื่อนไขที่ระบุ ลองขยายงบหรือเปลี่ยนแบรนด์/หมวดสินค้าดูครับ");
        assertThat(res.getMessage()).isEqualTo("ไม่พบแบรนด์ Apple ในระบบ จึงแสดงสินค้าแบรนด์อื่นให้แทน");
        verifyNoInteractions(narrationService);
    }

    @Test
    void query_nothingToFilterOn_isNotUnderstoodAndSkipsLlm() {
        when(queryParser.parse("วันนี้อากาศเป็นยังไง")).thenReturn(
                new RecommendationQueryParser.ParsedQuery(null, null, null, null, false, null));

        RecommendationResponse res = service.query("วันนี้อากาศเป็นยังไง");

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo("ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า");
        verifyNoInteractions(narrationService, productService);
    }

    // เดิมค้นทุกหมวดเรียงถูกไปแพง (ได้ของคนละประเภทปนกัน) — ตอนนี้ไม่รู้ประเภทสินค้าและไม่มี context ต้องถามกลับ
    @Test
    void query_budgetTierWithoutCategoryOrContext_asksForProductType() {
        when(queryParser.parse("อยากได้ของราคานักศึกษา")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                null, null, null, null, false, null, null, RecommendationQueryParser.PriceTier.BUDGET, "นักศึกษา"));

        RecommendationResponse res = service.query("อยากได้ของราคานักศึกษา");

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo(RecommendationService.ASK_CATEGORY_MESSAGE);
        assertThat(res.getCriteria()).isNull();
        verifyNoInteractions(productService, narrationService);
    }

    // แบรนด์ + ระดับราคา แต่ไม่มีหมวด ยังค้นทุกหมวดได้เหมือนเดิม และแจ้งว่าคิดช่วงราคาไม่ได้เพราะไม่รู้ประเภทสินค้า
    @Test
    void query_brandAndBudgetTierWithoutCategory_stillSearchesAndExplainsWhyNoPriceRange() {
        when(queryParser.parse("asus ราคานักศึกษา")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                null, null, null, "ASUS", false, null, null, RecommendationQueryParser.PriceTier.BUDGET, "นักศึกษา"));
        stubPool(List.of());

        RecommendationResponse res = service.query("asus ราคานักศึกษา");

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getMessage()).isEqualTo(
                "ตีความ \"นักศึกษา\" เป็นกลุ่มราคาประหยัด แต่ไม่ได้ระบุประเภทสินค้า จึงเรียงจากราคาถูกไปแพงแทน");
    }

    @Test
    void query_requestedQuantityAndBudgetTier_setPageSizeSortAndNotice() {
        when(queryParser.parse("หูฟังราคานักศึกษา 3 ชิ้น")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                "Headphone", null, new java.math.BigDecimal("890"), null, false, null,
                3, RecommendationQueryParser.PriceTier.BUDGET, "นักศึกษา"));
        when(productService.getRecommendableProducts(eq("Headphone"), isNull(), isNull(), any(), any(Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of()));

        RecommendationResponse res = service.query("หูฟังราคานักศึกษา 3 ชิ้น");

        org.mockito.ArgumentCaptor<Pageable> pageable = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(productService).getRecommendableProducts(any(), any(), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(3);
        assertThat(pageable.getValue().getSort().getOrderFor("priceMin").isAscending()).isTrue();
        assertThat(res.getMessage()).isEqualTo(
                "ตีความ \"นักศึกษา\" เป็นช่วงราคาไม่เกิน 890 บาท (กลุ่มราคาถูกสุด 30% ของหมวดนี้) เรียงจากราคาถูกไปแพง");
        assertThat(res.getReason()).isEqualTo("หมวด Headphone งบไม่เกิน 890 บาท (ตีความจากคำว่า \"นักศึกษา\")");
    }

    @Test
    void query_premiumTier_sortsByPriceDescending_defaultSizeIs5() {
        when(queryParser.parse("โน้ตบุ๊คพรีเมียม")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                "Notebook", new java.math.BigDecimal("45990"), null, null, false, null,
                null, RecommendationQueryParser.PriceTier.PREMIUM, "พรีเมียม"));
        when(productService.getRecommendableProducts(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of()));

        service.query("โน้ตบุ๊คพรีเมียม");

        org.mockito.ArgumentCaptor<Pageable> pageable = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(productService).getRecommendableProducts(any(), any(), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
        assertThat(pageable.getValue().getSort().getOrderFor("priceMin").isDescending()).isTrue();
    }

    // ---- จัดลำดับตามอาชีพ (soft scoring) ----

    private static com.itproject.backend.dto.ProductResponse notebook(int id, String spec) {
        return new com.itproject.backend.dto.ProductResponse(id, "Notebook", "ASUS", "Notebook N" + id, spec,
                new java.math.BigDecimal("20000"), new java.math.BigDecimal("20000"), null, null, null);
    }

    private static RecommendationQueryParser.ParsedQuery notebookWith(RecommendationQueryParser.Persona persona) {
        return new RecommendationQueryParser.ParsedQuery("Notebook", null, null, null, false, null,
                null, RecommendationQueryParser.PriceTier.NONE, null, persona);
    }

    private void stubPool(List<com.itproject.backend.dto.ProductResponse> pool) {
        when(productService.getRecommendableProducts(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(pool));
    }

    @Test
    void query_programmer_putsRam16PlusFirst_butKeepsOthersInResult() {
        when(queryParser.parse("โน้ตบุ๊คสำหรับโปรแกรมเมอร์"))
                .thenReturn(notebookWith(RecommendationQueryParser.Persona.PROGRAMMER));
        stubPool(List.of(
                notebook(1, "Intel Core i3 / 8GB DDR4 / 256GB SSD"),
                notebook(2, "Intel Celeron / 4GB DDR4 / 128GB SSD"),
                notebook(3, "Intel Core 5 120U | 16GB DDR5 | 512GB SSD"),
                notebook(4, "Ryzen 7 / 32GB LPDDR5X / 1TB SSD"),
                notebook(5, "Intel Core i5 / 8GB DDR4 / 512GB SSD")));

        RecommendationResponse res = service.query("โน้ตบุ๊คสำหรับโปรแกรมเมอร์");

        // ผ่านเกณฑ์ (3, 4) ขึ้นก่อนตามลำดับเดิม ตัวที่ไม่ผ่านยังอยู่ครบต่อท้าย เรียงตาม RAM ที่ใกล้เกณฑ์ (8GB 1, 5 ก่อน 4GB 2)
        assertThat(res.getProducts()).extracting("id").containsExactly(3, 4, 1, 5, 2);
        assertThat(res.getReason()).isEqualTo("หมวด Notebook เน้นสเปกที่เหมาะกับโปรแกรมเมอร์ (RAM 16GB ขึ้นไป)");
        assertThat(res.getMessage()).isEqualTo(
                "จัดลำดับให้สินค้าที่เหมาะกับโปรแกรมเมอร์ (RAM 16GB ขึ้นไป) ขึ้นก่อน — ตรงเกณฑ์ครบ 2 จาก 5 รายการที่แสดง");
    }

    @Test
    void query_videoEditor_ranksByRamAndGpu_fullMatchFirstThenPartial() {
        when(queryParser.parse("โน้ตบุ๊คสำหรับนักตัดต่อวิดีโอ"))
                .thenReturn(notebookWith(RecommendationQueryParser.Persona.VIDEO_EDITOR));
        stubPool(List.of(
                notebook(1, "Intel Core 5 / 16GB DDR5 / Intel Graphics"),             // 0 เกณฑ์
                notebook(2, "Ryzen 7 / 32GB DDR5 / Integrated Graphics"),             // RAM อย่างเดียว
                notebook(3, "Intel Core 7 / 16GB DDR5 / NVIDIA GeForce RTX 5060"),     // GPU อย่างเดียว
                notebook(4, "Intel Core Ultra 9 / 32GB DDR5 / NVIDIA GeForce RTX 5070"), // ครบ
                notebook(5, "Ryzen 5 / 32GB DDR5 / NVIDIA GeForce RTX 3050")));        // RAM อย่างเดียว (3050 ต่ำกว่าระดับกลาง)

        RecommendationResponse res = service.query("โน้ตบุ๊คสำหรับนักตัดต่อวิดีโอ");

        // ครบ 2 เกณฑ์ (4) -> ผ่าน 1 เกณฑ์เรียงตามความใกล้: 3 (RAM 0.5 + GPU 1) > 5 (RAM 1 + GPU 0.33) > 2 (RAM 1 + GPU 0) -> 1
        assertThat(res.getProducts()).extracting("id").containsExactly(4, 3, 5, 2, 1);
        assertThat(res.getMessage()).contains("ตรงเกณฑ์ครบ 1 จาก 5 รายการที่แสดง");
    }

    @Test
    void query_videoEditorNoFullMatch_closestSpecComesFirst_notJustCheapest() {
        when(queryParser.parse("โน้ตบุ๊คประหยัดสำหรับนักตัดต่อวิดีโอ"))
                .thenReturn(notebookWith(RecommendationQueryParser.Persona.VIDEO_EDITOR));
        stubPool(List.of(  // เรียงถูกไปแพงมาแล้ว
                notebook(1, "Intel Celeron / 4GB DDR4 / Intel UHD Graphics"),
                notebook(2, "Intel Core i3 / 8GB DDR4 / Intel UHD Graphics"),
                notebook(3, "Intel Core i5 / 16GB DDR4 / NVIDIA GeForce RTX 3050"),
                notebook(4, "Ryzen 5 / 16GB DDR5 / NVIDIA GeForce RTX 4050")));

        RecommendationResponse res = service.query("โน้ตบุ๊คประหยัดสำหรับนักตัดต่อวิดีโอ");

        assertThat(res.getProducts()).extracting("id").containsExactly(4, 3, 2, 1);
        assertThat(res.getMessage()).startsWith("ไม่พบสินค้าในเงื่อนไขนี้ที่ตรงเกณฑ์");
    }

    @Test
    void query_persona_fetchesLargerPoolThenCutsToRequestedSize() {
        when(queryParser.parse("โน้ตบุ๊คสำหรับโปรแกรมเมอร์")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                "Notebook", null, null, null, false, null, 2, RecommendationQueryParser.PriceTier.NONE, null,
                RecommendationQueryParser.Persona.PROGRAMMER));
        stubPool(List.of(notebook(1, "8GB DDR4"), notebook(2, "8GB DDR4"), notebook(3, "16GB DDR5")));

        RecommendationResponse res = service.query("โน้ตบุ๊คสำหรับโปรแกรมเมอร์");

        org.mockito.ArgumentCaptor<Pageable> pageable = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(productService).getRecommendableProducts(any(), any(), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isGreaterThan(2);
        assertThat(res.getProducts()).extracting("id").containsExactly(3, 1);
    }

    @Test
    void query_personaWithNoMatchingProducts_stillReturnsProductsAndSaysSo() {
        when(queryParser.parse("โน้ตบุ๊คสำหรับโปรแกรมเมอร์"))
                .thenReturn(notebookWith(RecommendationQueryParser.Persona.PROGRAMMER));
        stubPool(List.of(notebook(1, "4GB DDR4"), notebook(2, "8GB DDR4")));

        RecommendationResponse res = service.query("โน้ตบุ๊คสำหรับโปรแกรมเมอร์");

        assertThat(res.getProducts()).extracting("id").containsExactly(2, 1); // 8GB ใกล้เกณฑ์กว่า 4GB
        assertThat(res.getMessage()).isEqualTo(
                "ไม่พบสินค้าในเงื่อนไขนี้ที่ตรงเกณฑ์สำหรับโปรแกรมเมอร์ (RAM 16GB ขึ้นไป) จึงแสดงสินค้าที่ใกล้เคียงที่สุดแทน");
    }

    // เดิมเมินเงียบ ๆ — ตอนนี้ยังไม่จัดลำดับเหมือนเดิม แต่บอกผู้ใช้ตรง ๆ ว่าหมวดนี้ไม่มีเกณฑ์
    @Test
    void query_personaOnCategoryWithoutRamOrGpu_isNotRanked_andSaysSo() {
        when(queryParser.parse("หูฟังสำหรับโปรแกรมเมอร์")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                "Headphone", null, null, null, false, null, null, RecommendationQueryParser.PriceTier.NONE, null,
                RecommendationQueryParser.Persona.PROGRAMMER));
        stubPool(List.of());

        RecommendationResponse res = service.query("หูฟังสำหรับโปรแกรมเมอร์");

        org.mockito.ArgumentCaptor<Pageable> pageable = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(productService).getRecommendableProducts(any(), any(), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
        assertThat(res.getReason()).isEqualTo("หมวด Headphone");
        assertThat(res.getMessage()).isEqualTo(
                "ตอนนี้ยังไม่มีเกณฑ์จัดอันดับสำหรับโปรแกรมเมอร์ในหมวด Headphone จึงเรียงตามลำดับปกติ");
    }

    // ---- แชทต่อเนื่อง: context จากข้อความก่อนหน้า (ปัญหาเดิม: "หูฟัง" -> "งบไม่เกิน 2000" ได้สินค้าทุกหมวด) ----

    private static final RecommendationCriteria HEADPHONE_CONTEXT = new RecommendationCriteria("Headphone", null, null, null);

    private static RecommendationQueryParser.ParsedQuery parsed(String category, BigDecimal maxPrice,
                                                               List<String> unsupportedFeatures, boolean relativePrice) {
        return new RecommendationQueryParser.ParsedQuery(category, null, maxPrice, null, false, null, null,
                RecommendationQueryParser.PriceTier.NONE, null, RecommendationQueryParser.Persona.NONE,
                unsupportedFeatures, relativePrice);
    }

    private static ProductResponse priced(int id, String category, String price) {
        BigDecimal p = new BigDecimal(price);
        return new ProductResponse(id, category, "Logitech", category + " " + id, "", p, p, null, null, null);
    }

    private RecommendationLlmPayload capturedPayload() {
        ArgumentCaptor<RecommendationLlmPayload> payload = ArgumentCaptor.forClass(RecommendationLlmPayload.class);
        verify(narrationService).explainRecommendation(payload.capture());
        return payload.getValue();
    }

    @Test
    void followUp_budgetOnly_keepsHeadphoneCategoryFromContext() {
        when(queryParser.parse("ของบไม่เกิน 2000 สเปคดีๆ"))
                .thenReturn(parsed(null, new BigDecimal("2000"), List.of("สเปคดี"), false));
        when(productService.getRecommendableProducts(eq("Headphone"), isNull(), isNull(), eq(new BigDecimal("2000")),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of(priced(1, "Headphone", "1490"))));

        RecommendationResponse res = service.query("ของบไม่เกิน 2000 สเปคดีๆ", HEADPHONE_CONTEXT);

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getProducts()).extracting("category").containsOnly("Headphone");
        assertThat(res.getReason()).isEqualTo("หมวด Headphone งบไม่เกิน 2000 บาท");
        assertThat(res.getMessage()).contains("ค้นต่อจากเงื่อนไขก่อนหน้า: หมวด Headphone");
        assertThat(res.getCriteria()).isEqualTo(new RecommendationCriteria("Headphone", null, new BigDecimal("2000"), null));
        RecommendationLlmPayload payload = capturedPayload();
        assertThat(payload.criteria().category()).isEqualTo("Headphone");
        assertThat(payload.criteria().maxPrice()).isEqualByComparingTo("2000");
    }

    // "สเปคดี" ไม่มีเกณฑ์นิยาม -> ค้นหมวดเดิมตามลำดับปกติ (id) แล้วบอกตรง ๆ ว่ากรองตามสเปคไม่ได้ ไม่แต่งเกณฑ์จัดอันดับเอง
    @Test
    void followUp_goodSpec_keepsCategory_andSaysItCannotFilterBySpec() {
        when(queryParser.parse("ขอสเปคดีๆ")).thenReturn(parsed(null, null, List.of("สเปคดี"), false));
        when(productService.getRecommendableProducts(eq("Headphone"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(priced(1, "Headphone", "990"))));

        RecommendationResponse res = service.query("ขอสเปคดีๆ", HEADPHONE_CONTEXT);

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getMessage()).contains("ยังกรองตาม \"สเปคดี\" ไม่ได้");
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(productService).getRecommendableProducts(any(), any(), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getSort().getOrderFor("id")).isNotNull();
    }

    @Test
    void followUp_wirelessWithBudget_keepsCategory_andRanksWirelessFirst() {
        when(queryParser.parse("ขอแบบไร้สาย งบไม่เกิน 2000"))
                .thenReturn(parsed(null, new BigDecimal("2000"), List.of(), false)
                        .withFeatures(List.of(ProductFeature.WIRELESS)));
        ProductResponse wired = priced(1, "Headphone", "1990");
        wired.setProductName("HEADSET (หูฟัง) A WIRED");
        ProductResponse wireless = priced(2, "Headphone", "1490");
        wireless.setProductName("WIRELESS HEADSET (หูฟังไร้สาย) B");
        when(productService.getRecommendableProducts(eq("Headphone"), isNull(), isNull(), eq(new BigDecimal("2000")),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of(wired, wireless)));

        RecommendationResponse res = service.query("ขอแบบไร้สาย งบไม่เกิน 2000", HEADPHONE_CONTEXT);

        assertThat(res.getProducts()).extracting("id").containsExactly(2, 1);
        assertThat(res.getMessage())
                .contains("ค้นต่อจากเงื่อนไขก่อนหน้า: หมวด Headphone")
                .contains("จัดอันดับตามคุณสมบัติที่ขอ: \"ไร้สาย\" ตรง 1 จาก 2 ชิ้น")
                .doesNotContain("ยังกรองตาม");
        assertThat(res.getCriteria().features()).containsExactly("WIRELESS");
        // บอก AI ว่าชิ้นไหนตรงคุณสมบัติ (โค้ดคำนวณ) — AI ไม่ได้ตัดสินเอง
        RecommendationLlmPayload payload = capturedPayload();
        assertThat(payload.requestedFeatures()).containsExactly("ไร้สาย");
        assertThat(payload.products().get(0).matchedFeatures()).containsExactly("ไร้สาย");
        assertThat(payload.products().get(1).matchedFeatures()).isEmpty();
    }

    // ระบุหมวดใหม่เอง = หัวข้อใหม่: ใช้หมวด/งบของข้อความใหม่ ไม่พกแบรนด์หรืองบของหูฟังติดไป
    @Test
    void followUp_explicitNewCategory_switchesCategory_andDropsOldConditions() {
        when(queryParser.parse("เปลี่ยนเป็นเมาส์ งบไม่เกิน 1000"))
                .thenReturn(parsed("Mouse", new BigDecimal("1000"), List.of(), false));
        when(productService.getRecommendableProducts(eq("Mouse"), isNull(), isNull(), eq(new BigDecimal("1000")),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of(priced(2, "Mouse", "590"))));

        RecommendationResponse res = service.query("เปลี่ยนเป็นเมาส์ งบไม่เกิน 1000",
                new RecommendationCriteria("Headphone", null, new BigDecimal("2000"), "Logitech"));

        assertThat(res.getProducts()).extracting("id").containsExactly(2);
        // ไม่ได้ค้นต่อจากเงื่อนไขเดิม — มีแค่ข้อความว่าเรียงตามราคาใกล้งบ
        assertThat(res.getMessage()).isEqualTo("เรียงสินค้าที่ราคาใกล้งบ (60–100% ของงบ) ขึ้นก่อน");
        assertThat(res.getCriteria()).isEqualTo(new RecommendationCriteria("Mouse", null, new BigDecimal("1000"), null));
    }

    @Test
    void followUp_cheaperThanThis_asksForNumber_withoutSearchingOrGuessingBudget() {
        when(queryParser.parse("ขอถูกกว่านี้")).thenReturn(parsed(null, null, List.of(), true));

        RecommendationResponse res = service.query("ขอถูกกว่านี้",
                new RecommendationCriteria("Headphone", null, new BigDecimal("2000"), null));

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo(RecommendationService.RELATIVE_PRICE_MESSAGE);
        assertThat(res.getCriteria()).isNull(); // หน้าแชทเก็บ context เดิมไว้ ผู้ใช้พิมพ์งบเป็นตัวเลขต่อได้เลย
        verifyNoInteractions(productService, narrationService);
    }

    @Test
    void newChat_budgetOnly_asksForProductType_insteadOfSearchingAllCategories() {
        when(queryParser.parse("งบไม่เกิน 2000")).thenReturn(parsed(null, new BigDecimal("2000"), List.of(), false));

        RecommendationResponse res = service.query("งบไม่เกิน 2000", null);

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo(RecommendationService.ASK_CATEGORY_MESSAGE);
        verifyNoInteractions(productService, narrationService);
    }

    // context มาจาก client — ค่าที่ไม่มีจริง/ไม่สมเหตุสมผลต้องถูกทิ้ง ไม่เอาไปค้น (ถือว่าเริ่มคุยใหม่ -> ถามประเภทสินค้า)
    @Test
    void invalidContext_isIgnored_andNeverUsedAsSearchCondition() {
        when(queryParser.parse("งบไม่เกิน 2000")).thenReturn(parsed(null, new BigDecimal("2000"), List.of(), false));
        List<RecommendationCriteria> invalid = List.of(
                new RecommendationCriteria("Smartphone", null, null, null),                 // ไม่มีหมวดนี้ในระบบ
                new RecommendationCriteria("'; DROP TABLE products;--", null, null, null),
                new RecommendationCriteria("Headphone", null, null, "Apple"),                // แบรนด์ไม่มีในร้าน
                new RecommendationCriteria("Headphone", null, null, "Unknown"),              // ไม่ใช่แบรนด์จริง
                new RecommendationCriteria("Headphone", new BigDecimal("3000"), new BigDecimal("1000"), null),
                new RecommendationCriteria("Headphone", null, new BigDecimal("-1"), null),
                new RecommendationCriteria("Headphone", null, new BigDecimal("99999999999"), null),
                new RecommendationCriteria(null, new BigDecimal("100"), new BigDecimal("2000"), null)); // ไม่มีหัวข้อให้ต่อ

        for (RecommendationCriteria context : invalid) {
            RecommendationResponse res = service.query("งบไม่เกิน 2000", context);
            assertThat(res.getMessage()).as("context %s", context).isEqualTo(RecommendationService.ASK_CATEGORY_MESSAGE);
        }
        verifyNoInteractions(productService, narrationService);
    }

    @Test
    void candidatesOutsideCategoryOrBudget_areDroppedBeforeLlmPayload() {
        when(queryParser.parse("หูฟัง งบไม่เกิน 2000"))
                .thenReturn(parsed("Headphone", new BigDecimal("2000"), List.of(), false));
        stubPool(List.of(
                priced(1, "Headphone", "1490"),
                priced(2, "Mouse", "490"),        // ผิดหมวด
                priced(3, "Headphone", "2490"),   // เกินงบ
                new ProductResponse(4, "Headphone", "Logitech", "No price", "", null, null, null, null, null)));

        RecommendationResponse res = service.query("หูฟัง งบไม่เกิน 2000");

        assertThat(res.getProducts()).extracting("id").containsExactly(1);
        assertThat(capturedPayload().products()).extracting(LlmProductFact::productName).containsExactly("Headphone 1");
    }

    @Test
    void allCandidatesOutsideCriteria_answersNotFound_withoutCallingLlm() {
        when(queryParser.parse("หูฟัง")).thenReturn(parsed("Headphone", null, List.of(), false));
        stubPool(List.of(priced(2, "Mouse", "490"), priced(5, "Keyboard", "990")));

        RecommendationResponse res = service.query("หูฟัง");

        assertThat(res.getProducts()).isEmpty();
        assertThat(res.getNarration()).isEqualTo(RecommendationService.NO_MATCH_NARRATION);
        verifyNoInteractions(narrationService);
    }

    @Test
    void multiKeyCategory_keepsProductsFromEveryPartOfTheKey() {
        when(queryParser.parse("คอมเซ็ต")).thenReturn(parsed("Computer Set,Computer / PC", null, List.of(), false));
        stubPool(List.of(priced(1, "Computer Set", "15900"), priced(2, "Computer / PC", "12900")));

        assertThat(service.query("คอมเซ็ต").getProducts()).extracting("id").containsExactly(1, 2);
    }

    // ไม่มีสินค้าในงบ -> แจ้งไม่พบ ไม่ขยายงบ/เปลี่ยนหมวดเอง และยังส่ง criteria กลับ ให้ผู้ใช้ขยายงบต่อจากหมวดเดิมได้
    @Test
    void followUp_noProductsInBudget_saysNotFound_andKeepsCriteria() {
        when(queryParser.parse("งบไม่เกิน 100")).thenReturn(parsed(null, new BigDecimal("100"), List.of(), false));
        when(productService.getRecommendableProducts(eq("Headphone"), isNull(), isNull(), eq(new BigDecimal("100")),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        RecommendationResponse res = service.query("งบไม่เกิน 100", HEADPHONE_CONTEXT);

        assertThat(res.getProducts()).isEmpty();
        assertThat(res.getNarration()).isEqualTo(RecommendationService.NO_MATCH_NARRATION);
        assertThat(res.getCriteria()).isEqualTo(new RecommendationCriteria("Headphone", null, new BigDecimal("100"), null));
        verifyNoInteractions(narrationService);
    }

    // context ไม่ทำให้ข้อความที่ไม่เกี่ยวกับสินค้ากลายเป็นการค้นซ้ำชุดเดิม
    @Test
    void followUp_unrelatedMessage_isNotUnderstood_evenWithContext() {
        when(queryParser.parse("สวัสดีครับ")).thenReturn(parsed(null, null, List.of(), false));

        RecommendationResponse res = service.query("สวัสดีครับ", HEADPHONE_CONTEXT);

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo("ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า");
        verifyNoInteractions(productService, narrationService);
    }

    @Test
    void auto_doesNotReturnCriteria_soChatStartsFreshAfterAuto() {
        when(productRepository.findPricedNewestFirst(any(Pageable.class))).thenReturn(List.of(product(1, "Notebook")));

        assertThat(service.auto().getCriteria()).isNull();
    }

    // ---- persona ในแชทต่อเนื่อง ----

    private static RecommendationQueryParser.ParsedQuery personaQuery(String category, BigDecimal maxPrice,
                                                                     RecommendationQueryParser.Persona persona) {
        return new RecommendationQueryParser.ParsedQuery(category, null, maxPrice, null, false, null, null,
                RecommendationQueryParser.PriceTier.NONE, null, persona);
    }

    private static RecommendationCriteria context(String category, String maxPrice, String persona) {
        return new RecommendationCriteria(category, null, maxPrice == null ? null : new BigDecimal(maxPrice), null, persona);
    }

    private Pageable capturedPageable() {
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(productService).getRecommendableProducts(any(), any(), any(), any(), pageable.capture());
        return pageable.getValue();
    }

    // ปัญหาเดิม: "แนะนำโน้ตบุ๊ก" -> "แล้วแบบสำหรับคนทำงานละ" ได้ "ไม่เข้าใจคำขอ"
    @Test
    void followUp_officeWorker_keepsNotebook_rankedByOfficeFeature() {
        when(queryParser.parse("แล้วแบบสำหรับคนทำงานละ"))
                .thenReturn(personaQuery(null, null, RecommendationQueryParser.Persona.OFFICE_WORKER));
        when(productService.getRecommendableProducts(eq("Notebook"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(priced(1, "Notebook", "15990"))));

        RecommendationResponse res = service.query("แล้วแบบสำหรับคนทำงานละ", context("Notebook", null, null));

        assertThat(res.isUnderstood()).isTrue();
        // "คนทำงาน" = คุณสมบัติ "ใช้ทำงาน" -> ดึงทุกชิ้นที่ผ่านตัวกรองมาให้คะแนน
        assertThat(capturedPageable().getPageSize()).isGreaterThan(5);
        assertThat(res.getMessage())
                .contains("ค้นต่อจากเงื่อนไขก่อนหน้า: หมวด Notebook")
                .contains("ไม่มีข้อมูล \"ใช้ทำงาน\"") // สินค้าทดสอบไม่มีสเปก (ไม่มี Office) -> บอกตรง ๆ
                .doesNotContain("ยังไม่มีเกณฑ์จัดอันดับสำหรับคนทำงาน");
        assertThat(res.getReason()).isEqualTo("หมวด Notebook เน้นคุณสมบัติ: ใช้ทำงาน");
        assertThat(res.getCriteria()).isEqualTo(new RecommendationCriteria("Notebook", null, null, null, "OFFICE_WORKER"));
        // persona ที่ไม่ได้ใช้จัดลำดับต้องไม่ไปถึง LLM — กันไม่ให้ LLM เขียนว่า "เหมาะกับคนทำงาน"
        assertThat(capturedPayload().reason()).doesNotContain("คนทำงาน");
    }

    @Test
    void followUp_programmer_keepsNotebookAndBudget_andRanksByRam() {
        when(queryParser.parse("สำหรับโปรแกรมเมอร์"))
                .thenReturn(personaQuery(null, null, RecommendationQueryParser.Persona.PROGRAMMER));
        when(productService.getRecommendableProducts(eq("Notebook"), isNull(), isNull(), eq(new BigDecimal("20000")),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of(
                        notebook(1, "Intel Core i3 / 8GB DDR4 / 256GB SSD"),
                        notebook(2, "Intel Core 5 120U | 16GB DDR5 | 512GB SSD"))));

        RecommendationResponse res = service.query("สำหรับโปรแกรมเมอร์", context("Notebook", "20000", null));

        assertThat(capturedPageable().getPageSize()).isGreaterThan(5);
        assertThat(res.getProducts()).extracting("id").containsExactly(2, 1);
        assertThat(res.getReason()).isEqualTo("หมวด Notebook งบไม่เกิน 20000 บาท เน้นสเปกที่เหมาะกับโปรแกรมเมอร์ (RAM 16GB ขึ้นไป)");
        assertThat(res.getCriteria().persona()).isEqualTo("PROGRAMMER");
    }

    @Test
    void followUp_newPersona_replacesOldPersona_keepsCategoryAndBudget() {
        when(queryParser.parse("แล้วสำหรับนักตัดต่อล่ะ"))
                .thenReturn(personaQuery(null, null, RecommendationQueryParser.Persona.VIDEO_EDITOR));
        stubPool(List.of(notebook(1, "Ryzen 7 / 32GB DDR5 / NVIDIA GeForce RTX 5060")));

        RecommendationResponse res = service.query("แล้วสำหรับนักตัดต่อล่ะ", context("Notebook", "30000", "PROGRAMMER"));

        assertThat(res.getCriteria()).isEqualTo(
                new RecommendationCriteria("Notebook", null, new BigDecimal("30000"), null, "VIDEO_EDITOR"));
        assertThat(res.getReason()).contains("เน้นสเปกที่เหมาะกับนักตัดต่อวิดีโอ");
    }

    @Test
    void followUp_budgetOnly_keepsInheritedPersonaRanking() {
        when(queryParser.parse("งบ 40000"))
                .thenReturn(personaQuery(null, new BigDecimal("40000"), RecommendationQueryParser.Persona.NONE));
        stubPool(List.of(notebook(1, "Ryzen 7 / 32GB DDR5 / NVIDIA GeForce RTX 5060")));

        RecommendationResponse res = service.query("งบ 40000", context("Notebook", "30000", "VIDEO_EDITOR"));

        assertThat(capturedPageable().getPageSize()).isGreaterThan(5);
        assertThat(res.getReason()).isEqualTo(
                "หมวด Notebook งบไม่เกิน 40000 บาท เน้นสเปกที่เหมาะกับนักตัดต่อวิดีโอ (RAM 32GB ขึ้นไป และการ์ดจอแยกระดับกลางขึ้นไป)");
        assertThat(res.getCriteria().persona()).isEqualTo("VIDEO_EDITOR");
    }

    @Test
    void followUp_officeWorkerOnHeadphone_rankedByMicrophone_noDataSaysSo() {
        when(queryParser.parse("แล้วแบบสำหรับคนทำงานล่ะ"))
                .thenReturn(personaQuery(null, null, RecommendationQueryParser.Persona.OFFICE_WORKER));
        stubPool(List.of(priced(1, "Headphone", "990")));

        RecommendationResponse res = service.query("แล้วแบบสำหรับคนทำงานล่ะ", HEADPHONE_CONTEXT);

        // หูฟังสำหรับทำงาน = มีไมค์ — สินค้าทดสอบไม่มีข้อมูลไมค์ จึงบอกว่าไม่มีข้อมูล
        assertThat(res.getMessage()).contains("ไม่มีข้อมูล \"ใช้ทำงาน\"")
                .doesNotContain("ยังไม่มีเกณฑ์จัดอันดับสำหรับคนทำงาน");
        assertThat(res.getCriteria().persona()).isEqualTo("OFFICE_WORKER");
    }

    @Test
    void followUp_influencerOnNotebook_notRanked_andSaysSo() {
        when(queryParser.parse("สำหรับ Influencer"))
                .thenReturn(personaQuery(null, null, RecommendationQueryParser.Persona.INFLUENCER));
        stubPool(List.of(priced(1, "Notebook", "25990")));

        RecommendationResponse res = service.query("สำหรับ Influencer", context("Notebook", null, null));

        assertThat(capturedPageable().getPageSize()).isEqualTo(5);
        assertThat(res.getMessage()).contains(
                "ตอนนี้ยังไม่มีเกณฑ์จัดอันดับสำหรับInfluencer/Content Creatorในหมวด Notebook จึงเรียงตามลำดับปกติ");
        assertThat(res.getCriteria().persona()).isEqualTo("INFLUENCER");
    }

    // gate: persona อย่างเดียวในแชทใหม่ ต้องถามประเภทสินค้า ไม่ค้นทุกหมวด
    @Test
    void newChat_personaOnly_asksForProductType() {
        when(queryParser.parse("แนะนำสำหรับ Influencer"))
                .thenReturn(personaQuery(null, null, RecommendationQueryParser.Persona.INFLUENCER));
        when(queryParser.parse("แนะนำสำหรับ Influencer งบ 2000"))
                .thenReturn(personaQuery(null, new BigDecimal("2000"), RecommendationQueryParser.Persona.INFLUENCER));

        for (String message : List.of("แนะนำสำหรับ Influencer", "แนะนำสำหรับ Influencer งบ 2000")) {
            RecommendationResponse res = service.query(message, null);
            assertThat(res.isUnderstood()).as(message).isFalse();
            assertThat(res.getMessage()).as(message).isEqualTo(RecommendationService.ASK_CATEGORY_MESSAGE);
            assertThat(res.getCriteria()).as(message).isNull();
        }
        verifyNoInteractions(productService, narrationService);
    }

    @Test
    void switchCategoryWithPersona_usesNewCategoryAndPersona_andSaysNoRankingForMouse() {
        when(queryParser.parse("เปลี่ยนเป็นเมาส์สำหรับโปรแกรมเมอร์"))
                .thenReturn(personaQuery("Mouse", null, RecommendationQueryParser.Persona.PROGRAMMER));
        when(productService.getRecommendableProducts(eq("Mouse"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(priced(2, "Mouse", "590"))));

        RecommendationResponse res = service.query("เปลี่ยนเป็นเมาส์สำหรับโปรแกรมเมอร์",
                context("Headphone", "2000", "OFFICE_WORKER"));

        assertThat(res.getCriteria()).isEqualTo(new RecommendationCriteria("Mouse", null, null, null, "PROGRAMMER"));
        assertThat(res.getMessage()).isEqualTo(
                "ตอนนี้ยังไม่มีเกณฑ์จัดอันดับสำหรับโปรแกรมเมอร์ในหมวด Mouse จึงเรียงตามลำดับปกติ");
    }

    @Test
    void switchCategoryWithoutPersona_doesNotCarryOldPersona() {
        when(queryParser.parse("เมาส์")).thenReturn(personaQuery("Mouse", null, RecommendationQueryParser.Persona.NONE));
        stubPool(List.of(priced(2, "Mouse", "590")));

        RecommendationResponse res = service.query("เมาส์", context("Notebook", null, "PROGRAMMER"));

        assertThat(res.getCriteria().persona()).isNull();
        assertThat(res.getMessage()).isNull();
    }

    @Test
    void invalidContextPersona_discardsWholeContext() {
        when(queryParser.parse("งบไม่เกิน 2000")).thenReturn(parsed(null, new BigDecimal("2000"), List.of(), false));

        for (String persona : List.of("HACKER", "NONE", "programmer")) {
            RecommendationResponse res = service.query("งบไม่เกิน 2000", context("Headphone", null, persona));
            assertThat(res.getMessage()).as(persona).isEqualTo(RecommendationService.ASK_CATEGORY_MESSAGE);
        }
        verifyNoInteractions(productService, narrationService);
    }

    // gate: context มี persona ไม่ได้ทำให้ข้อความที่ไม่เข้าใจกลายเป็นการค้นซ้ำ
    @Test
    void followUp_unrelatedMessage_withPersonaContext_isNotUnderstood() {
        when(queryParser.parse("อืม")).thenReturn(personaQuery(null, null, RecommendationQueryParser.Persona.NONE));

        RecommendationResponse res = service.query("อืม", context("Notebook", "30000", "PROGRAMMER"));

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo("ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า");
        verifyNoInteractions(productService, narrationService);
    }

    @Test
    void multiplePersonas_askToChoose_withoutSearching_withOrWithoutContext() {
        when(queryParser.parse("โปรแกรมเมอร์ที่ตัดต่อวิดีโอด้วย โน้ตบุ๊ค")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                "Notebook", null, null, null, false, null, null, RecommendationQueryParser.PriceTier.NONE, null,
                RecommendationQueryParser.Persona.NONE, List.of(), false,
                List.of(RecommendationQueryParser.Persona.PROGRAMMER, RecommendationQueryParser.Persona.VIDEO_EDITOR)));

        for (RecommendationCriteria ctx : java.util.Arrays.asList(null, context("Notebook", "30000", "OFFICE_WORKER"))) {
            RecommendationResponse res = service.query("โปรแกรมเมอร์ที่ตัดต่อวิดีโอด้วย โน้ตบุ๊ค", ctx);
            assertThat(res.isUnderstood()).isFalse();
            assertThat(res.getMessage()).isEqualTo(
                    "ข้อความนี้มีหลายการใช้งาน (โปรแกรมเมอร์, นักตัดต่อวิดีโอ) ต้องการให้แนะนำสำหรับแบบไหนเป็นหลักครับ");
            assertThat(res.getCriteria()).isNull(); // หน้าแชทเก็บ context เดิมไว้ ผู้ใช้ตอบ "โปรแกรมเมอร์" ต่อได้
            assertThat(res.getProducts()).isEmpty();
        }
        verifyNoInteractions(productService, narrationService);
    }

    // ---- หลายแบรนด์ / แบรนด์ไม่มีสินค้าในหมวดที่ขอ ----

    @Test
    void multipleBrands_askToChoose_withoutSearching() {
        when(queryParser.parse("เปรียบเทียบโน้ตบุ๊ก asus กับ acer")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                "Notebook", null, null, null, false, null, null, RecommendationQueryParser.PriceTier.NONE, null,
                RecommendationQueryParser.Persona.NONE, List.of(), false, List.of(), List.of("ACER", "ASUS")));

        RecommendationResponse res = service.query("เปรียบเทียบโน้ตบุ๊ก asus กับ acer", context("Notebook", "30000", null));

        assertThat(res.isUnderstood()).isFalse();
        assertThat(res.getMessage()).isEqualTo("ข้อความนี้มีหลายแบรนด์ (ACER, ASUS) ต้องการให้แนะนำแบรนด์ไหนเป็นหลักครับ");
        assertThat(res.getCriteria()).isNull(); // หน้าแชทเก็บ context เดิมไว้ ผู้ใช้ตอบ "asus" ต่อได้
        verifyNoInteractions(productService, narrationService);
    }

    private static RecommendationQueryParser.ParsedQuery brandQuery(String category, String brand, String maxPrice) {
        return new RecommendationQueryParser.ParsedQuery(category, null, maxPrice == null ? null : new BigDecimal(maxPrice),
                brand, false, null);
    }

    @Test
    void brandWithoutProductsInCategory_saysWhereTheBrandIs_andDoesNotSwitchCategory() {
        when(queryParser.parse("ลำโพง JBL ไม่เกิน 3000")).thenReturn(brandQuery("Speaker", "JBL", "3000"));
        stubPool(List.of());
        when(productRepository.findRecommendableCategoriesByBrand("JBL")).thenReturn(List.of("Headphone"));

        RecommendationResponse res = service.query("ลำโพง JBL ไม่เกิน 3000");

        assertThat(res.getProducts()).isEmpty();
        assertThat(res.getNarration()).isEqualTo(RecommendationService.NO_MATCH_NARRATION);
        assertThat(res.getMessage()).isEqualTo("แบรนด์ JBL ไม่มีสินค้าในหมวด Speaker (มีในหมวด: Headphone)");
        assertThat(res.getCriteria().category()).isEqualTo("Speaker"); // ไม่เปลี่ยนไปหมวดหูฟังเอง
        verifyNoInteractions(narrationService);
    }

    @Test
    void brandWithNoRecommendableProductsAnywhere_saysSoWithoutCategoryList() {
        when(queryParser.parse("ลำโพง EGA")).thenReturn(brandQuery("Speaker", "EGA", null));
        stubPool(List.of());
        when(productRepository.findRecommendableCategoriesByBrand("EGA")).thenReturn(List.of());

        assertThat(service.query("ลำโพง EGA").getMessage()).isEqualTo("แบรนด์ EGA ไม่มีสินค้าในหมวด Speaker");
    }

    // แบรนด์มีสินค้าในหมวดนี้ แค่ไม่อยู่ในงบ -> ใช้ "ไม่พบ" ปกติ ไม่บอกว่าแบรนด์ไม่มีสินค้าหมวดนี้
    @Test
    void brandHasCategoryButNothingInBudget_noMismatchNotice() {
        when(queryParser.parse("ลำโพง Logitech ไม่เกิน 100")).thenReturn(brandQuery("Speaker", "LOGITECH", "100"));
        stubPool(List.of());
        when(productRepository.findRecommendableCategoriesByBrand("LOGITECH")).thenReturn(List.of("Mouse", "Speaker"));

        RecommendationResponse res = service.query("ลำโพง Logitech ไม่เกิน 100");

        assertThat(res.getMessage()).isNull();
        assertThat(res.getNarration()).isEqualTo(RecommendationService.NO_MATCH_NARRATION);
    }

    @Test
    void multiKeyCategory_brandInAnyPart_isNotAMismatch() {
        when(queryParser.parse("คอมเซ็ต asus")).thenReturn(brandQuery("Computer Set,Computer / PC", "ASUS", null));
        stubPool(List.of());
        when(productRepository.findRecommendableCategoriesByBrand("ASUS")).thenReturn(List.of("Computer / PC", "Notebook"));

        assertThat(service.query("คอมเซ็ต asus").getMessage()).isNull();
    }

    @Test
    void compareExplain_missingId_throwsThaiNotFound() {
        when(productService.compareProducts(List.of(2, 99999999))).thenReturn(List.of(
                new com.itproject.backend.dto.ProductResponse(2, "Notebook", "ASUS", "P2", "", null, null, null, null, null)));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.compareExplain(List.of(2, 99999999)))
                .isInstanceOf(com.itproject.backend.exception.ProductNotFoundException.class)
                .hasMessage("ไม่พบสินค้ารหัส 99999999 กรุณาเลือกสินค้าที่ต้องการเปรียบเทียบใหม่");
        verifyNoInteractions(narrationService);
    }

    private static Product product(int id, String category) {
        Product p = new Product();
        p.setId(id);
        p.setCategory(category);
        p.setBrand("HP");
        p.setProductName("P" + id);
        return p;
    }

    // ===================== คุณสมบัติ + AI สำรอง =====================

    /** หมวดหูฟัง ไม่มีคุณสมบัติจากกฎ; unknown = มีคำที่กฎไม่รู้จัก */
    private static RecommendationQueryParser.ParsedQuery headphoneQuery(boolean unknown, List<ProductFeature> features) {
        return new RecommendationQueryParser.ParsedQuery("Headphone", null, null, null, false, null, null,
                RecommendationQueryParser.PriceTier.NONE, null, RecommendationQueryParser.Persona.NONE,
                List.of(), false, List.of(), List.of(), features, unknown);
    }

    private void stubHeadphones() {
        ProductResponse plain = priced(1, "Headphone", "990");
        plain.setProductName("Headset OKER (SM-350)");
        ProductResponse anc = priced(2, "Headphone", "1990");
        anc.setProductName("หูฟังไร้สาย Blue Box Sphere Max ANC");
        when(productService.getRecommendableProducts(eq("Headphone"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(plain, anc)));
    }

    @Test
    void unknownWords_noRuleFeatures_asksAiFallback_andSaysItWasInterpreted() {
        when(queryParser.parse("หูฟังไว้ฟังเพลงตอนนั่งรถไฟ")).thenReturn(headphoneQuery(true, List.of()));
        when(featureFallback.infer("หูฟังไว้ฟังเพลงตอนนั่งรถไฟ")).thenReturn(List.of(ProductFeature.NOISE_CANCELLING));
        stubHeadphones();

        RecommendationResponse res = service.query("หูฟังไว้ฟังเพลงตอนนั่งรถไฟ");

        assertThat(res.getProducts()).extracting("id").containsExactly(2, 1);
        assertThat(res.getMessage()).contains("ตีความจากคำถามว่าต้องการ \"ตัดเสียงรบกวน\" (AI ช่วยตีความ)")
                .contains("\"ตัดเสียงรบกวน\" ตรง 1 จาก 2 ชิ้น");
        assertThat(res.getCriteria().features()).containsExactly("NOISE_CANCELLING");
    }

    @Test
    void aiFallbackFindsNothing_orFails_chatStillAnswers() {
        when(queryParser.parse("หูฟังไว้ฟังเพลงตอนนั่งรถไฟ")).thenReturn(headphoneQuery(true, List.of()));
        when(featureFallback.infer("หูฟังไว้ฟังเพลงตอนนั่งรถไฟ")).thenReturn(List.of()); // FeatureFallback คืนว่างเมื่อ AI ล้ม
        when(productService.getRecommendableProducts(eq("Headphone"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(priced(1, "Headphone", "990"))));

        RecommendationResponse res = service.query("หูฟังไว้ฟังเพลงตอนนั่งรถไฟ");

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getProducts()).extracting("id").containsExactly(1);
        assertThat(res.getMessage()).isNull();
        assertThat(res.getCriteria().features()).isNull();
    }

    @Test
    void ruleFeaturesFound_orNoUnknownWords_doesNotAskAi() {
        when(queryParser.parse("หูฟังตัดเสียงรบกวน")).thenReturn(headphoneQuery(true, List.of(ProductFeature.NOISE_CANCELLING)));
        stubHeadphones();
        service.query("หูฟังตัดเสียงรบกวน");

        when(queryParser.parse("หูฟัง")).thenReturn(headphoneQuery(false, List.of()));
        service.query("หูฟัง");

        verifyNoInteractions(featureFallback);
    }

    @Test
    void followUp_withoutFeatures_keepsFeaturesFromContext() {
        when(queryParser.parse("งบไม่เกิน 3000")).thenReturn(parsed(null, new BigDecimal("3000"), List.of(), false));
        when(productService.getRecommendableProducts(eq("Headphone"), isNull(), isNull(), eq(new BigDecimal("3000")),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of(priced(1, "Headphone", "2990"))));

        RecommendationResponse res = service.query("งบไม่เกิน 3000",
                new RecommendationCriteria("Headphone", null, null, null, null, List.of("GAMING", "NOT_A_FEATURE")));

        assertThat(res.getCriteria().features()).containsExactly("GAMING");
        assertThat(res.getReason()).contains("เน้นคุณสมบัติ: เกมมิ่ง");
    }

    // ===== ค้นด้วยสเปค (SpecQuery + SpecFilter) =====

    private static RecommendationQueryParser.ParsedQuery specQuery(String category, String message, boolean unknownWords) {
        return new RecommendationQueryParser.ParsedQuery(category, null, null, null, false, null, null, RecommendationQueryParser.PriceTier.NONE, null,
                RecommendationQueryParser.Persona.NONE, List.of(), false, List.of(), List.of(), List.of(), unknownWords,
                com.itproject.backend.llm.SpecQuery.extract(message, category).constraints());
    }

    private static ProductResponse specNotebook(int id, String spec) {
        BigDecimal p = new BigDecimal("30000");
        return new ProductResponse(id, "Notebook", "ASUS", "Notebook " + id, spec, p, p, null, null, null);
    }

    @Test
    void query_ramMoreThan16_filtersBySpec_andNeverAsksAiToGuessFeatures() {
        // เดิม: "ขอดูโน๊ตบุ๊ค RAM เกิน 16" -> AI สำรองเดาเป็น "เกมมิ่ง" และได้รุ่น RAM 8GB ปนมา
        when(queryParser.parse("ขอดูโน๊ตบุ๊ค ram เกิน 16")).thenReturn(specQuery("Notebook", "ขอดูโน๊ตบุ๊ค ram เกิน 16", true));
        ProductResponse ram8 = specNotebook(1, "15.6 inch / Intel Core 5 210H / 8GB DDR5 / 512GB SSD / GeForce RTX 3050 6GB / Win 11");
        ProductResponse ram16 = specNotebook(2, "16.0 inch / Intel Core i5-14450HX / 16GB DDR5 / 512GB SSD / GeForce RTX 5050 8GB / Win 11");
        ProductResponse ram32 = specNotebook(3, "16.0 inch / Intel Core i7-14650HX / 32GB DDR5 / 1TB SSD / GeForce RTX 5060 8GB / Win 11");
        when(productService.getRecommendableProducts(eq("Notebook"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ram8, ram16, ram32)));

        RecommendationResponse res = service.query("ขอดูโน๊ตบุ๊ค ram เกิน 16");

        assertThat(res.isUnderstood()).isTrue();
        assertThat(res.getProducts()).extracting(ProductResponse::getId).containsExactly(3);
        assertThat(res.getMessage()).contains("กรองตามสเปค: RAM มากกว่า 16 GB — พบ 1 รุ่นที่ตรง");
        verifyNoInteractions(featureFallback);
    }

    @Test
    void query_specWithNoMatchingProduct_saysSoWithoutCallingLlm() {
        when(queryParser.parse("โน้ตบุ๊ค ram เกิน 64")).thenReturn(specQuery("Notebook", "โน้ตบุ๊ค ram เกิน 64", false));
        when(productService.getRecommendableProducts(eq("Notebook"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(specNotebook(1, "15.6 inch / Intel Core i5 / 16GB DDR5 / 512GB SSD / Win 11"))));

        RecommendationResponse res = service.query("โน้ตบุ๊ค ram เกิน 64");

        assertThat(res.getProducts()).isEmpty();
        assertThat(res.getMessage()).contains("พบ 0 รุ่นที่ตรง");
        verify(narrationService, never()).explainRecommendation(any());
    }

    @Test
    void query_specThatThisCategoryCannotRead_isReported_notUsedToFilter() {
        when(queryParser.parse("โน้ตบุ๊ค dpi 16000")).thenReturn(specQuery("Notebook", "โน้ตบุ๊ค dpi 16000", false));
        when(productService.getRecommendableProducts(eq("Notebook"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(specNotebook(1, "15.6 inch / Intel Core i5 / 16GB DDR5 / 512GB SSD / Win 11"))));

        RecommendationResponse res = service.query("โน้ตบุ๊ค dpi 16000");

        assertThat(res.getProducts()).extracting(ProductResponse::getId).containsExactly(1);
        assertThat(res.getMessage()).contains("ยังกรองตาม \"DPI\" ในหมวดนี้ไม่ได้");
    }
}
