package com.itproject.backend.controller;

import com.itproject.backend.entity.Product;
import com.itproject.backend.exception.LlmUnavailableException;
import com.itproject.backend.llm.OllamaClient;
import com.itproject.backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.stream.Collectors;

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
@SpringBootTest
class RecommendationControllerTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ProductRepository productRepository;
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
    void query_blankMessage_returns400() throws Exception {
        mvc.perform(post("/api/recommend/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void compareExplain_worksWithoutLogin() throws Exception {
        List<Product> products = productRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 2));
        assumeThat(products).as("ต้องมีสินค้าใน DB อย่างน้อย 2 ชิ้น").hasSize(2);
        String ids = products.stream().map(p -> String.valueOf(p.getId())).collect(Collectors.joining(","));
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายเปรียบเทียบ");

        mvc.perform(get("/api/recommend/compare-explain").param("ids", ids))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.narration").value("คำอธิบายเปรียบเทียบ"));
    }

    @Test
    void ollamaDown_returns503WithThaiMessage() throws Exception {
        when(ollamaClient.generate(anyString(), anyString()))
                .thenThrow(new LlmUnavailableException("Ollama request failed"));

        mvc.perform(get("/api/recommend/auto"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("บริการ AI ไม่พร้อมใช้งาน"));
    }

    @Test
    void otherEndpointsStillRequireLogin() throws Exception {
        // permitAll ของ /api/recommend ต้องไม่ไปเปิด endpoint อื่นที่ต้อง login
        mvc.perform(get("/api/favorites")).andExpect(status().is4xxClientError());
        mvc.perform(post("/api/recommend/auto")).andExpect(status().is4xxClientError());
    }
}
