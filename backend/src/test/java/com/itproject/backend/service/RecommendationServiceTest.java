package com.itproject.backend.service;

import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.entity.Favorite;
import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.llm.LlmNarrationService;
import com.itproject.backend.llm.RecommendationQueryParser;
import com.itproject.backend.repository.FavoriteRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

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

    private RecommendationService service;

    @BeforeEach
    void setUp() {
        service = new RecommendationService(productService, productRepository, favoriteRepository,
                userRepository, queryParser, narrationService);
        lenient().when(narrationService.explainRecommendation(any())).thenReturn("คำอธิบาย");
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
                        new com.itproject.backend.dto.ProductResponse(5, "Mouse", "ASUS", "ASUS TUF M3", "", null, null, null, null, null))));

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

    @Test
    void query_budgetTierWithoutCategory_explainsWhyNoPriceRange() {
        when(queryParser.parse("อยากได้ของราคานักศึกษา")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                null, null, null, null, false, null, null, RecommendationQueryParser.PriceTier.BUDGET, "นักศึกษา"));
        when(productService.getRecommendableProducts(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of()));

        RecommendationResponse res = service.query("อยากได้ของราคานักศึกษา");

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

    @Test
    void query_personaOnCategoryWithoutRamOrGpu_isIgnoredSilently() {
        when(queryParser.parse("หูฟังสำหรับโปรแกรมเมอร์")).thenReturn(new RecommendationQueryParser.ParsedQuery(
                "Headphone", null, null, null, false, null, null, RecommendationQueryParser.PriceTier.NONE, null,
                RecommendationQueryParser.Persona.PROGRAMMER));
        stubPool(List.of());

        RecommendationResponse res = service.query("หูฟังสำหรับโปรแกรมเมอร์");

        org.mockito.ArgumentCaptor<Pageable> pageable = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(productService).getRecommendableProducts(any(), any(), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
        assertThat(res.getReason()).isEqualTo("หมวด Headphone");
        assertThat(res.getMessage()).isNull();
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
}
