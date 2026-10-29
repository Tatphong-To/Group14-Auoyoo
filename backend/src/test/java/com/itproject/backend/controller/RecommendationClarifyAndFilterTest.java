package com.itproject.backend.controller;

import com.jayway.jsonpath.JsonPath;
import com.itproject.backend.llm.OllamaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * /api/recommend/* ผ่าน security chain จริง — mock OllamaClient เท่านั้น (ไม่เรียก Ollama จริง)
 * parser รู้จักหมวดจากตาราง category_group (RecommendationQueryParser.buildCategoryTerms) — หมวดที่ไม่มีในตารางนี้
 * ถูกตอบว่า "ยังไม่มีสินค้าประเภทนี้" ก่อนเงื่อนไขอื่น จึงต้องเลือกคำถามตามหมวดที่ fixture มีใน category_group
 * TC-AI-003: หลาย persona ในข้อความเดียว -> ถามกลับว่าแบบไหนหลัก ไม่เดา และไม่เรียก AI (RecommendationService.query)
 * TC-AI-004: สินค้าไม่มีราคา / exclude_from_recommend ต้องไม่ถูกแนะนำ — ใช้สินค้าสังเคราะห์ (source = 'SYNTHETIC')
 *   ของ fixture seeded-synthetic ในหมวด Mouse (ไม่มีราคา) และ Speaker (ถูกยกเว้น)
 * assertion ทุกข้อแนบ HTTP status + response body ไว้ในข้อความเมื่อไม่ผ่าน (body มีแต่ข้อมูลสินค้าสังเคราะห์)
 */
@SpringBootTest(properties = {
        // ยก limit ให้สูงจะได้ไม่ชน 429 (429 ทดสอบแยกใน RecommendationRateLimitTest)
        "app.recommend.rate-limit.guest-per-window=1000",
        "app.recommend.rate-limit.user-per-window=1000"
})
class RecommendationClarifyAndFilterTest {

    /** หมวดที่ fixture สังเคราะห์มีสินค้าที่ไม่ควรถูกแนะนำ -> คำถามที่ parser แปลเป็นหมวดนั้น (CATEGORY_SYNONYMS) */
    private static final Map<String, String> QUESTION_BY_CATEGORY = new LinkedHashMap<>();
    static {
        QUESTION_BY_CATEGORY.put("Mouse", "แนะนำเมาส์");
        QUESTION_BY_CATEGORY.put("Speaker", "แนะนำลำโพง");
    }

    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private OllamaClient ollamaClient;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    // TC-AI-003: หมวด Keyboard มีใน category_group ของ fixture; persona 2 แบบ (PROGRAMMER, VIDEO_EDITOR) ในข้อความเดียว
    @Test
    void conflictingPersonas_askWhichOneInsteadOfGuessing() throws Exception {
        requireParserCategory("Keyboard");

        Http r = send(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"คีย์บอร์ดสำหรับโปรแกรมเมอร์ที่ตัดต่อวิดีโอด้วย\"}"));

        assertThat(r.status).as(r.describe()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(r.body, "$.understood")).as(r.describe()).isFalse();
        assertThat((List<?>) JsonPath.read(r.body, "$.products")).as(r.describe()).isEmpty();
        assertThat((String) JsonPath.read(r.body, "$.message")).as(r.describe())
                .isEqualTo("ข้อความนี้มีหลายการใช้งาน (โปรแกรมเมอร์, นักตัดต่อวิดีโอ) ต้องการให้แนะนำสำหรับแบบไหนเป็นหลักครับ");
        verifyNoInteractions(ollamaClient);
    }

    // TC-AI-004: แนะนำตามคำถาม แยกตรวจทีละหมวด
    @Test
    void recommendationsOverHttp_skipUnpricedAndExcludedSyntheticProducts() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");
        requireSyntheticNonRecommendables();

        for (Map.Entry<String, String> entry : QUESTION_BY_CATEGORY.entrySet()) {
            String category = entry.getKey();
            List<Integer> notRecommendable = jdbc.queryForList(
                    "SELECT id FROM products WHERE category = ? AND (price_min IS NULL OR price_max IS NULL OR exclude_from_recommend)",
                    Integer.class, category);
            List<Integer> recommendable = jdbc.queryForList(
                    "SELECT id FROM products WHERE category = ? AND price_min IS NOT NULL AND price_max IS NOT NULL AND NOT exclude_from_recommend",
                    Integer.class, category);

            Http r = send(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"message\":\"" + entry.getValue() + "\"}"));
            String where = "[หมวด " + category + ", คำถาม \"" + entry.getValue() + "\"] " + r.describe();

            assertThat(r.status).as(where).isEqualTo(200);
            List<Integer> returned = JsonPath.read(r.body, "$.products[*].id");
            // เป้าหมายหลักของ TC: ไม่มีสินค้าไม่มีราคา/ถูกยกเว้นในผลแนะนำ
            assertThat(returned).as(where)
                    .doesNotContainAnyElementsOf(notRecommendable)
                    .isSubsetOf(recommendable);

            // ตรวจว่าคำถามถูกแปลเป็นหมวดนี้จริงได้เฉพาะเมื่อ parser รู้จักหมวดนี้ (มีใน category_group)
            if (parserKnowsCategory(category)) {
                assertThat(criteriaCategory(r.body)).as(where).isEqualTo(category);
                if (!recommendable.isEmpty()) {
                    assertThat(returned).as(where + " — หมวดนี้มีสินค้าที่แนะนำได้ ผลจึงต้องไม่ว่าง").isNotEmpty();
                }
            }
        }
    }

    // TC-AI-004: โหมดแนะนำอัตโนมัติ (ผู้ใช้ไม่ login = สินค้าใหม่ล่าสุด) ไม่ผูกกับ parser จึงครอบคลุมสินค้าที่ถูกยกเว้นใน Speaker ด้วย
    @Test
    void autoRecommendations_skipUnpricedAndExcludedSyntheticProducts() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");
        requireSyntheticNonRecommendables();

        // ต้องมีสินค้าที่ไม่ควรแนะนำอยู่ในกลุ่มใหม่ล่าสุด 5 ชิ้น (CANDIDATE_LIMIT) — ไม่งั้นเทสต์ไม่ได้พิสูจน์การกรอง
        List<Integer> newestNotRecommendable = jdbc.queryForList(
                "SELECT id FROM (SELECT * FROM products ORDER BY created_at DESC LIMIT 5) newest "
                        + "WHERE price_min IS NULL OR price_max IS NULL OR exclude_from_recommend",
                Integer.class);
        if (newestNotRecommendable.isEmpty()) {
            throw new IllegalStateException("ต้องมีสินค้าไม่มีราคาหรือถูกยกเว้นใน 5 ชิ้นใหม่ล่าสุดของ DB ทดสอบ (fixture seeded-synthetic)");
        }
        List<Integer> recommendable = jdbc.queryForList(
                "SELECT id FROM products WHERE price_min IS NOT NULL AND price_max IS NOT NULL AND NOT exclude_from_recommend",
                Integer.class);

        Http r = send(get("/api/recommend/auto"));
        String where = "[GET /api/recommend/auto] " + r.describe();

        assertThat(r.status).as(where).isEqualTo(200);
        List<Integer> returned = JsonPath.read(r.body, "$.products[*].id");
        assertThat(returned).as(where)
                .isNotEmpty()
                .doesNotContainAnyElementsOf(newestNotRecommendable)
                .isSubsetOf(recommendable);
    }

    /** fixture ต้องมีสินค้าสังเคราะห์ทั้งแบบไม่มีราคาและแบบถูกยกเว้นในหมวดที่ตรวจ */
    private void requireSyntheticNonRecommendables() {
        String categories = String.join("','", QUESTION_BY_CATEGORY.keySet());
        String base = "SELECT COUNT(*) FROM products WHERE source = 'SYNTHETIC' AND category IN ('" + categories + "') AND ";
        long unpriced = jdbc.queryForObject(base + "(price_min IS NULL OR price_max IS NULL)", Long.class);
        long excluded = jdbc.queryForObject(base + "exclude_from_recommend", Long.class);
        if (unpriced == 0 || excluded == 0) {
            throw new IllegalStateException("ต้องใช้ fixture seeded-synthetic: ต้องมีสินค้าสังเคราะห์ที่ไม่มีราคา และที่ถูกยกเว้นในหมวด "
                    + QUESTION_BY_CATEGORY.keySet());
        }
    }

    private boolean parserKnowsCategory(String categoryKey) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM category_group WHERE category_key = ?", Long.class, categoryKey);
        return n != null && n > 0;
    }

    private void requireParserCategory(String categoryKey) {
        if (!parserKnowsCategory(categoryKey)) {
            throw new IllegalStateException("ต้องมี category_group ที่ category_key = '" + categoryKey + "' ใน DB ทดสอบ");
        }
    }

    /** criteria.category หรือ null เมื่อ response ไม่มี criteria (คำตอบแบบถามกลับ/ไม่มีหมวดนี้) */
    private static Object criteriaCategory(String body) {
        try {
            Object criteria = JsonPath.read(body, "$.criteria");
            return criteria instanceof Map<?, ?> map ? map.get("category") : null;
        } catch (com.jayway.jsonpath.PathNotFoundException e) {
            return null;
        }
    }

    private Http send(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        return new Http(response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
    }

    private record Http(int status, String body) {
        String describe() {
            return "HTTP " + status + " body=" + body;
        }
    }
}
