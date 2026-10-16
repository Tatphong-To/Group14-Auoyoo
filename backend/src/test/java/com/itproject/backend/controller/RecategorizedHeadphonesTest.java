package com.itproject.backend.controller;

import com.itproject.backend.llm.OllamaClient;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * หูฟังที่ migration 015 ย้ายจากหมวดลำโพง ต้องถูก AI แนะนำดึงไปได้ — DB จริง (อ่านอย่างเดียว), mock OllamaClient (ไม่เรียก Ollama จริง)
 */
@SpringBootTest(properties = {
        "app.recommend.rate-limit.guest-per-window=1000",
        "app.recommend.rate-limit.user-per-window=1000"
})
class RecategorizedHeadphonesTest {

    private static final Path MIGRATION = Path.of("..", "database", "migrations", "015_fix_misclassified_products.sql");
    private static final Pattern ROW = Pattern.compile("\\(\\d+, '([^']+)', 'Speaker', 'Headphone'\\)");

    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private OllamaClient ollamaClient;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("หูฟังที่ตรงเงื่อนไขครับ");
    }

    /** url ของหูฟังที่ migration 015 ย้ายจาก Speaker -> Headphone */
    private static List<String> movedHeadphoneUrls() throws Exception {
        List<String> urls = new ArrayList<>();
        Matcher m = ROW.matcher(Files.readString(MIGRATION, StandardCharsets.UTF_8));
        while (m.find()) urls.add(m.group(1));
        return urls;
    }

    @Test
    void migration015_movedAllHeadsetsOutOfSpeaker() throws Exception {
        List<String> urls = movedHeadphoneUrls();
        assertThat(urls).hasSize(127);
        String placeholders = String.join(",", urls.stream().map(u -> "?").toList());
        Integer stillSpeaker = jdbc.queryForObject(
                "SELECT COUNT(*) FROM products WHERE category = 'Speaker' AND url IN (" + placeholders + ")",
                Integer.class, urls.toArray());
        assertThat(stillSpeaker).as("ต้องรัน migration 015 แล้ว").isZero();
    }

    @Test
    void gamingHeadphoneUnder1500_includesMovedHeadsets() throws Exception {
        List<String> moved = movedHeadphoneUrls();
        String body = mvc.perform(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"หูฟังเกมมิ่งงบ 1,500\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat((Boolean) JsonPath.read(body, "$.understood")).isTrue();
        assertThat((String) JsonPath.read(body, "$.criteria.category")).isEqualTo("Headphone");
        assertThat(((Number) JsonPath.read(body, "$.criteria.maxPrice")).intValue()).isEqualTo(1500);

        List<String> categories = JsonPath.read(body, "$.products[*].category");
        List<Number> prices = JsonPath.read(body, "$.products[*].priceMax");
        List<String> urls = JsonPath.read(body, "$.products[*].url");
        assertThat(categories).isNotEmpty().containsOnly("Headphone");
        assertThat(prices).allSatisfy(p -> assertThat(p.doubleValue()).isLessThanOrEqualTo(1500));
        // เดิมหูฟังกลุ่มนี้อยู่หมวดลำโพง AI ไม่เคยดึงมาแนะนำได้
        assertThat(urls).anyMatch(moved::contains);
    }
}
