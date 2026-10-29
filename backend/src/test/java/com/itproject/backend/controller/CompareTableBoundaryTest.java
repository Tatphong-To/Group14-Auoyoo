package com.itproject.backend.controller;

import com.jayway.jsonpath.JsonPath;
import com.itproject.backend.llm.OllamaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/products/compare-table ผ่าน security chain จริง กับสินค้าใน DB ทดสอบ (อ่านอย่างเดียว) — mock OllamaClient (ตารางไม่เรียก AI)
 * TC-CMP-001 (ส่วน Backend เท่านั้น): 1/4/5 รายการได้ 200, 6 รายการได้ 400 ตาม app.recommend.max-compare-ids
 *   ขีดจำกัด 4 รายการของ Frontend ไม่อยู่ในเทสต์นี้ — ต้องตรวจแยกฝั่ง Frontend
 * TC-CMP-002: ids=a,a,b -> ตัดรหัสซ้ำ เหลือสินค้า 2 รายการไม่ซ้ำกัน (CompareService.normalizeIds)
 */
@SpringBootTest
class CompareTableBoundaryTest {

    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @Value("${app.recommend.max-compare-ids}") private int maxCompareIds;
    @MockitoBean private OllamaClient ollamaClient;

    private MockMvc mvc;
    private List<Integer> ids;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ids = jdbc.queryForList("SELECT id FROM products ORDER BY id LIMIT 5", Integer.class);
        if (ids.size() < 5) {
            throw new IllegalStateException("ต้องมีสินค้าอย่างน้อย 5 ชิ้นใน DB ทดสอบ");
        }
    }

    // TC-CMP-001
    @Test
    void backendLimitIs5() {
        assertThat(maxCompareIds).isEqualTo(5);
    }

    // TC-CMP-001
    @Test
    void oneFourAndFiveProducts_areAccepted() throws Exception {
        for (int n : new int[] {1, 4, 5}) {
            List<Integer> requested = ids.subList(0, n);
            String body = mvc.perform(get("/api/products/compare-table").param("ids", csv(requested)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.products.length()").value(n))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            List<Integer> returned = JsonPath.read(body, "$.products[*].product.id");
            assertThat(returned).containsExactlyInAnyOrderElementsOf(requested);
        }
        verifyNoInteractions(ollamaClient);
    }

    // TC-CMP-001: เกินเพดานถูกปฏิเสธก่อนโหลดสินค้า
    @Test
    void sixDistinctProducts_areRejectedWith400() throws Exception {
        String six = csv(ids) + "," + (ids.get(4) + 1_000_000);
        mvc.perform(get("/api/products/compare-table").param("ids", six))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("เปรียบเทียบได้สูงสุด 5 ชิ้น"));
    }

    // TC-CMP-002
    @Test
    void duplicateIds_areCollapsed_soNoProductAppearsTwice() throws Exception {
        int a = ids.get(0);
        int b = ids.get(1);
        String body = mvc.perform(get("/api/products/compare-table").param("ids", a + "," + a + "," + b))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        List<Integer> returned = JsonPath.read(body, "$.products[*].product.id");
        assertThat(returned).hasSize(2).doesNotHaveDuplicates().containsExactlyInAnyOrder(a, b);
    }

    private static String csv(List<Integer> values) {
        return values.stream().map(String::valueOf).collect(Collectors.joining(","));
    }
}
