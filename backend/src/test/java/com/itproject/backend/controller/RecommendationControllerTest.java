package com.itproject.backend.controller;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.entity.Product;
import com.itproject.backend.exception.LlmBusyException;
import com.itproject.backend.exception.LlmUnavailableException;
import com.itproject.backend.llm.OllamaClient;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.service.CategoryPriceRangeCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ทดสอบ /api/recommend/* ผ่าน security filter chain + GlobalExceptionHandler จริง (ต้องมี DB เหมือน BackendApplicationTests)
 * mock แค่ OllamaClient เพื่อไม่ต้องพึ่ง Ollama และจำลองตอน Ollama ล่มได้
 */
@SpringBootTest(properties = {
        // เทสต์ในคลาสนี้แชร์ limiter ตัวเดียวกัน — ยก limit ให้สูงจะได้ไม่ชน 429 (429 ทดสอบแยกใน RecommendationRateLimitTest)
        "app.recommend.rate-limit.guest-per-window=1000",
        "app.recommend.rate-limit.user-per-window=1000"
})
class RecommendationControllerTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ProductRepository productRepository;
    @Autowired private CategoryPriceRangeCache priceRangeCache;
    @Autowired private com.itproject.backend.service.ProductService productService;
    @Value("${llm.num-predict}") private int numPredict;
    @MockitoBean private OllamaClient ollamaClient;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void auto_worksWithoutLogin() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");

        mvc.perform(get("/api/recommend/auto"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(true))
                .andExpect(jsonPath("$.reason").value("สินค้าใหม่ล่าสุด"))
                .andExpect(jsonPath("$.products").isArray());
    }

    @Test
    void query_worksWithoutLogin() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");

        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"notebook งบ 30000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products").isArray());
    }

    @Test
    void query_budgetTierAndQuantity_usesRealPercentileAndSortsCheapestFirst() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");
        // เรียก native query percentile จริงผ่าน Hibernate (unit test ของ parser mock cache ไว้)
        CategoryPriceRangeCache.PriceBounds bounds = priceRangeCache.boundsFor("Headphone").orElse(null);
        assumeThat(bounds).as("ต้องมีหูฟังที่มีราคาใน DB").isNotNull();

        String body = mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"หูฟังราคานักศึกษา 3 ชิ้น\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(3))
                .andExpect(jsonPath("$.message").value("ตีความ \"นักศึกษา\" เป็นช่วงราคาไม่เกิน "
                        + bounds.budgetMax().toPlainString() + " บาท (กลุ่มราคาถูกสุด 30% ของหมวดนี้) เรียงจากราคาถูกไปแพง"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        List<Number> rawMins = com.jayway.jsonpath.JsonPath.read(body, "$.products[*].priceMin");
        List<Number> rawMaxes = com.jayway.jsonpath.JsonPath.read(body, "$.products[*].priceMax");
        List<Double> priceMins = rawMins.stream().map(Number::doubleValue).toList();
        List<Double> priceMaxes = rawMaxes.stream().map(Number::doubleValue).toList();
        assertThat(priceMins).isSorted();
        assertThat(priceMaxes).allSatisfy(p -> assertThat(p).isLessThanOrEqualTo(bounds.budgetMax().doubleValue()));
    }

    @Test
    void query_maxQuantity_returns10ProductsAndNarrationBudgetCoversThem() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");
        assumeThat(productRepository.countByCategory().stream()
                .filter(c -> "Mouse".equals(c.getCategory())).mapToLong(c -> c.getCount()).sum())
                .as("ต้องมีเมาส์ใน DB อย่างน้อย 10 ชิ้น").isGreaterThanOrEqualTo(10);

        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"ขอเมาส์ 10 ชิ้น\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(10))
                .andExpect(jsonPath("$.narration").value("คำอธิบายจาก AI"));
        // เพดานโทเคนต้องเผื่อคำตอบ 10 ชิ้น (5 ชิ้นวัดได้ ~1,100 โทเคน) ไม่งั้นรายการท้าย ๆ ถูกตัดทิ้ง
        assertThat(numPredict).isGreaterThanOrEqualTo(2400);
    }

    @Test
    void query_brandAndBudgetWithoutCategory_isUnderstoodAndCallsLlm() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");

        String body = mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"อยากได้ asus งบ 20000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(true))
                .andExpect(jsonPath("$.reason").value("ทุกหมวด แบรนด์ ASUS งบไม่เกิน 20000 บาท"))
                .andExpect(jsonPath("$.narration").value("คำอธิบายจาก AI"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        List<String> brands = com.jayway.jsonpath.JsonPath.read(body, "$.products[*].brand");
        List<Number> priceMaxes = com.jayway.jsonpath.JsonPath.read(body, "$.products[*].priceMax");
        assertThat(brands).isNotEmpty().allMatch("ASUS"::equals);
        assertThat(priceMaxes).allSatisfy(p -> assertThat(p.doubleValue()).isLessThanOrEqualTo(20000));
        org.mockito.Mockito.verify(ollamaClient, org.mockito.Mockito.atLeastOnce()).generate(anyString(), anyString());
    }

    // ปัญหาเดิม: "แนะนำหูฟัง" -> "ของบไม่เกิน 2000 สเปคดีๆ" ได้สินค้าทุกหมวด — ตอนนี้หน้าแชทส่ง criteria เดิมกลับมาเป็น context
    @Test
    void query_followUpWithContext_staysInHeadphoneWithinBudget() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");

        String first = mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"ช่วยแนะนำหูฟังที่น่าใช้หน่อย\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.criteria.category").value("Headphone"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Object criteria = com.jayway.jsonpath.JsonPath.read(first, "$.criteria");
        String context = new tools.jackson.databind.ObjectMapper().writeValueAsString(criteria);

        String body = mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"ของบไม่เกิน 2000 สเปคดีๆ\",\"context\":" + context + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(true))
                .andExpect(jsonPath("$.reason").value("หมวด Headphone งบไม่เกิน 2000 บาท"))
                .andExpect(jsonPath("$.criteria.category").value("Headphone"))
                .andExpect(jsonPath("$.criteria.maxPrice").value(2000))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        List<String> categories = com.jayway.jsonpath.JsonPath.read(body, "$.products[*].category");
        List<Number> priceMaxes = com.jayway.jsonpath.JsonPath.read(body, "$.products[*].priceMax");
        String message = com.jayway.jsonpath.JsonPath.read(body, "$.message");
        assertThat(categories).isNotEmpty().allMatch("Headphone"::equals);
        assertThat(priceMaxes).allSatisfy(p -> assertThat(p.doubleValue()).isLessThanOrEqualTo(2000));
        assertThat(message).contains("ค้นต่อจากเงื่อนไขก่อนหน้า").contains("\"สเปคดี\"");
    }

    // ปัญหาเดิม: "แนะนำโน้ตบุ๊ก" -> "แล้วแบบสำหรับคนทำงานละ" ได้ "ไม่เข้าใจคำขอ"
    @Test
    void query_personaFollowUp_keepsNotebook_andCarriesPersonaInCriteria() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");

        String first = mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"แนะนำโน้ตบุ๊ก\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.criteria.category").value("Notebook"))
                .andExpect(jsonPath("$.criteria.persona").value(org.hamcrest.Matchers.nullValue()))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Object criteria = com.jayway.jsonpath.JsonPath.read(first, "$.criteria");
        String context = new tools.jackson.databind.ObjectMapper().writeValueAsString(criteria);

        String body = mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"แล้วแบบสำหรับคนทำงานละ\",\"context\":" + context + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(true))
                .andExpect(jsonPath("$.criteria.category").value("Notebook"))
                .andExpect(jsonPath("$.criteria.persona").value("OFFICE_WORKER"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        List<String> categories = com.jayway.jsonpath.JsonPath.read(body, "$.products[*].category");
        String message = com.jayway.jsonpath.JsonPath.read(body, "$.message");
        assertThat(categories).isNotEmpty().allMatch("Notebook"::equals);
        // "คนทำงาน" = คุณสมบัติ "ใช้ทำงาน" (เช่น โน้ตบุ๊กที่มี Office) — จัดอันดับให้แล้ว ไม่ใช่ "ยังไม่มีเกณฑ์" แบบเดิม
        assertThat(message).contains("\"ใช้ทำงาน\"").doesNotContain("ยังไม่มีเกณฑ์จัดอันดับสำหรับคนทำงาน");
    }

    // รอบเทียบโมเดล Q29: เดิมกรองแค่ ACER เงียบ ๆ
    @Test
    void query_twoBrands_asksWhichBrand() throws Exception {
        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"เปรียบเทียบโน้ตบุ๊ก asus กับ acer ว่าอันไหนดีกว่า\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(false))
                .andExpect(jsonPath("$.message").value("ข้อความนี้มีหลายแบรนด์ (ACER, ASUS) ต้องการให้แนะนำแบรนด์ไหนเป็นหลักครับ"))
                .andExpect(jsonPath("$.products").isEmpty());
        org.mockito.Mockito.verifyNoInteractions(ollamaClient);
    }

    // รอบเทียบโมเดล Q31: JBL ในร้านมีแค่หูฟัง — ต้องบอกเหตุผล ไม่ใช่แค่ "ไม่พบ"
    @Test
    void query_brandWithoutThatCategory_explainsWhereTheBrandIs() throws Exception {
        assumeThat(productRepository.findRecommendableCategoriesByBrand("JBL"))
                .as("ข้อมูลจริง: JBL มีเฉพาะหูฟัง").containsExactly("Headphone");

        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"ลำโพง JBL ไม่เกิน 3000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(true))
                .andExpect(jsonPath("$.products").isEmpty())
                .andExpect(jsonPath("$.criteria.category").value("Speaker"))
                .andExpect(jsonPath("$.message").value("แบรนด์ JBL ไม่มีสินค้าในหมวด Speaker (มีในหมวด: Headphone)"));
        org.mockito.Mockito.verifyNoInteractions(ollamaClient);
    }

    @Test
    void query_forgedContextPersona_isIgnored() throws Exception {
        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"งบไม่เกิน 2000\",\"context\":{\"category\":\"Headphone\",\"persona\":\"ADMIN\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(false))
                .andExpect(jsonPath("$.products").isEmpty());
    }

    @Test
    void query_budgetOnlyInNewChat_asksForProductType() throws Exception {
        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"งบไม่เกิน 2000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(false))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("ต้องการสินค้าประเภทไหน")))
                .andExpect(jsonPath("$.products").isEmpty());
        org.mockito.Mockito.verifyNoInteractions(ollamaClient);
    }

    @Test
    void query_forgedContextCategory_isIgnored() throws Exception {
        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"งบไม่เกิน 2000\",\"context\":{\"category\":\"NotARealCategory\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.understood").value(false))
                .andExpect(jsonPath("$.products").isEmpty());
    }

    // สินค้าไม่มีราคา (JIB ขึ้น "N/A" / หมดชั่วคราว) ห้ามถูกแนะนำ แต่หน้าดูสินค้าทั่วไปยังเห็นได้
    @Test
    void recommendQueriesSkipProductsWithoutPrice_butBrowseStillShowsThem() {
        long browseUnpriced = productService.getProducts("Computer Hardware", null, null, null, null, PageRequest.of(0, 5000))
                .getContent().stream().filter(p -> p.getPriceMin() == null || p.getPriceMax() == null).count();
        assumeThat(browseUnpriced).as("ต้องมีสินค้าไม่มีราคาใน DB").isPositive();

        assertThat(productService.getRecommendableProducts("Computer Hardware", null, null, null, PageRequest.of(0, 5000))
                .getContent())
                .isNotEmpty()
                .allSatisfy(p -> {
                    assertThat(p.getPriceMin()).isNotNull();
                    assertThat(p.getPriceMax()).isNotNull();
                });
        assertThat(productRepository.findPricedNewestFirst(PageRequest.of(0, 10_000)))
                .isNotEmpty()
                .allSatisfy(p -> assertThat(p.getPriceMin()).isNotNull());
    }

    // สินค้าที่ migrations/006 ตั้ง exclude_from_recommend (LED Wall ฯลฯ ในหมวด Monitor) ห้ามถูกแนะนำ แต่หน้าดูสินค้าทั่วไปยังเห็นได้
    @Test
    void recommendQueriesSkipExcludedProducts_butBrowseStillShowsThem() {
        java.util.Set<Integer> excludedIds = productRepository.findAll().stream()
                .filter(Product::isExcludeFromRecommend)
                .map(Product::getId)
                .collect(java.util.stream.Collectors.toSet());
        assumeThat(excludedIds).as("ต้องรัน database/migrations/006 แล้ว").isNotEmpty();

        assertThat(productService.getProducts("Monitor", null, null, null, null, PageRequest.of(0, 5000)).getContent())
                .extracting(ProductResponse::getId).containsAnyElementsOf(excludedIds);
        assertThat(productService.getRecommendableProducts("Monitor", null, null, null,
                        PageRequest.of(0, 5000, org.springframework.data.domain.Sort.by(
                                org.springframework.data.domain.Sort.Direction.DESC, "priceMin"))).getContent())
                .isNotEmpty()
                .extracting(ProductResponse::getId).doesNotContainAnyElementsOf(excludedIds);
        assertThat(productRepository.findPricedNewestFirst(PageRequest.of(0, 10_000)))
                .extracting(Product::getId).doesNotContainAnyElementsOf(excludedIds);
    }

    @Test
    void query_blankMessage_returns400WithThaiMessage() throws Exception {
        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("กรุณาพิมพ์ข้อความที่ต้องการค้นหา"));
    }

    @Test
    void query_missingMessageField_returns400WithThaiMessage() throws Exception {
        mvc.perform(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("กรุณาพิมพ์ข้อความที่ต้องการค้นหา"));
    }

    @Test
    void query_bodyIsNotJson_returns400WithThaiMessage() throws Exception {
        mvc.perform(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON).content("this is not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("รูปแบบข้อมูลไม่ถูกต้อง")));
    }

    @Test
    void otherEndpointsKeepTheirOriginalValidationMessages() throws Exception {
        // ข้อความภาษาไทยจำกัดแค่ /api/recommend — endpoint อื่นต้องได้ข้อความเดิมจาก GlobalExceptionHandler
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("this is not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed or missing request body"));
    }

    @Test
    void compareExplain_unknownId_returns404WithThaiMessage() throws Exception {
        List<Product> products = productRepository.findPricedNewestFirst(PageRequest.of(0, 1));
        assumeThat(products).as("ต้องมีสินค้าใน DB อย่างน้อย 1 ชิ้น").hasSize(1);

        mvc.perform(get("/api/recommend/compare-explain").param("ids", products.get(0).getId() + ",99999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("ไม่พบสินค้ารหัส 99999999 กรุณาเลือกสินค้าที่ต้องการเปรียบเทียบใหม่"));
    }

    @Test
    void compareExplain_duplicateIdsAreCollapsedBeforeTheLimit() throws Exception {
        List<Product> products = productRepository.findPricedNewestFirst(PageRequest.of(0, 1));
        assumeThat(products).hasSize(1);
        String id = String.valueOf(products.get(0).getId());
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายเปรียบเทียบ");

        // 6 ค่าแต่เป็นสินค้าชิ้นเดียว -> ไม่โดนเพดาน 5 ชิ้น
        mvc.perform(get("/api/recommend/compare-explain").param("ids", String.join(",", java.util.Collections.nCopies(6, id))))
                .andExpect(status().isOk());
    }

    @Test
    void compareExplain_nonNumericId_returns400WithThaiMessage() throws Exception {
        mvc.perform(get("/api/recommend/compare-explain").param("ids", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("รหัสสินค้าต้องเป็นตัวเลขเท่านั้น"));
    }

    @Test
    void query_messageOver300Chars_returns400WithThaiMessage() throws Exception {
        String tooLong = "ก".repeat(301);

        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"" + tooLong + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("ข้อความยาวเกินไป พิมพ์ได้ไม่เกิน 300 ตัวอักษร"));
    }

    @Test
    void query_messageOf300Chars_isAccepted() throws Exception {
        String max = "ก".repeat(300);

        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"" + max + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void compareExplain_moreThan5Ids_returns400WithThaiMessage() throws Exception {
        mvc.perform(get("/api/recommend/compare-explain").param("ids", "1,2,3,4,5,6"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("เปรียบเทียบได้สูงสุด 5 ชิ้น"));
    }

    @Test
    void compareExplain_worksWithoutLogin() throws Exception {
        List<Product> products = productRepository.findPricedNewestFirst(PageRequest.of(0, 2));
        assumeThat(products).as("ต้องมีสินค้าใน DB อย่างน้อย 2 ชิ้น").hasSize(2);
        String ids = products.stream().map(p -> String.valueOf(p.getId())).collect(Collectors.joining(","));
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายเปรียบเทียบ");

        mvc.perform(get("/api/recommend/compare-explain").param("ids", ids))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.narration").value("คำอธิบายเปรียบเทียบ"));
    }

    // Ollama ล่ม/คิวเต็ม: ยังได้สินค้า + คำอธิบายแบบแม่แบบ (เดิมทั้งคำขอตอบ 503) — 503 ของ LLM เหลือเฉพาะที่ไม่มีทางเลือกอื่น
    @Test
    void ollamaDown_stillRecommends_withTemplatedNarration() throws Exception {
        when(ollamaClient.generate(anyString(), anyString()))
                .thenThrow(new LlmUnavailableException("Ollama request failed"));

        mvc.perform(get("/api/recommend/auto"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.narration").value(org.hamcrest.Matchers.startsWith("จากข้อมูลที่มี")));
    }

    @Test
    void ollamaBusy_stillRecommends_withTemplatedNarration() throws Exception {
        when(ollamaClient.generate(anyString(), anyString()))
                .thenThrow(new LlmBusyException("All Ollama slots are in use"));

        mvc.perform(get("/api/recommend/auto"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.narration").value(org.hamcrest.Matchers.startsWith("จากข้อมูลที่มี")));
    }

    @Test
    void otherEndpointsStillRequireLogin() throws Exception {
        // permitAll ของ /api/recommend ต้องไม่ไปเปิด endpoint อื่นที่ต้อง login
        mvc.perform(get("/api/favorites")).andExpect(status().is4xxClientError());
        mvc.perform(post("/api/recommend/auto")).andExpect(status().is4xxClientError());
    }
}
