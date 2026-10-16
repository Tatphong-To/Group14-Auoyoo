package com.itproject.backend.controller;

import com.itproject.backend.entity.Product;
import com.itproject.backend.exception.LlmUnavailableException;
import com.itproject.backend.llm.OllamaClient;
import com.itproject.backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ตารางเปรียบเทียบ + AI วิเคราะห์/ถามเพิ่ม ผ่าน security chain จริง กับสินค้าจริงใน DB (อ่านอย่างเดียว)
 * mock OllamaClient — ไม่เรียก Ollama จริง
 */
@SpringBootTest(properties = {
        "app.recommend.rate-limit.guest-per-window=1000",
        "app.recommend.rate-limit.user-per-window=1000"
})
class CompareEndpointsTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ProductRepository productRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @MockitoBean private OllamaClient ollamaClient;

    private MockMvc mvc;
    private List<Product> mice;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        // เลือกตามหมวดตรง ๆ — ไม่พึ่งลำดับแถวในตาราง (UPDATE ทั้งตารางทำให้ลำดับจริงเปลี่ยน)
        List<Integer> ids = jdbc.queryForList("SELECT id FROM products WHERE category = 'Mouse' ORDER BY id LIMIT 2", Integer.class);
        mice = productRepository.findByIdIn(ids);
        if (mice.size() < 2) {
            throw new IllegalStateException("ต้องมีเมาส์อย่างน้อย 2 ชิ้นใน DB");
        }
    }

    private String ids() {
        return mice.get(0).getId() + "," + mice.get(1).getId();
    }

    @Test
    void table_isPublic_andNeedsNoAi() throws Exception {
        mvc.perform(get("/api/products/compare-table").param("ids", ids()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(2))
                .andExpect(jsonPath("$.products[0].categoryLabel").value("เมาส์"))
                .andExpect(jsonPath("$.rows[0].key").value("price"))
                .andExpect(jsonPath("$.sameKind").value(true));
    }

    @Test
    void table_tooManyIds_400() throws Exception {
        mvc.perform(get("/api/products/compare-table").param("ids", "1,2,3,4,5,6"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void analysis_guestAllowed_badAiTwice_502() throws Exception {
        when(ollamaClient.generateJson(anyString(), anyString())).thenReturn("not json");
        mvc.perform(post("/api/recommend/compare-analysis").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + ids() + "]}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("วิเคราะห์ไม่สำเร็จ"));
    }

    @Test
    void analysis_ollamaDown_502NotGeneric503() throws Exception {
        when(ollamaClient.generateJson(anyString(), anyString())).thenThrow(new LlmUnavailableException("down"));
        mvc.perform(post("/api/recommend/compare-analysis").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + ids() + "],\"refresh\":true}"))
                .andExpect(status().isBadGateway());
    }

    @Test
    void ask_returnsAnswer_andRejectsLongQuestion() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("ไม่มีข้อมูลน้ำหนักของทั้งสองรุ่น");
        mvc.perform(post("/api/recommend/compare-ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + ids() + "],\"question\":\"ตัวไหนเบากว่า\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("ไม่มีข้อมูลน้ำหนักของทั้งสองรุ่น"));

        mvc.perform(post("/api/recommend/compare-ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + ids() + "],\"question\":\"" + "ก".repeat(301) + "\"}"))
                .andExpect(status().isBadRequest());
    }
}
