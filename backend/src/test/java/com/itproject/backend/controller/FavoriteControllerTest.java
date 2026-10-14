package com.itproject.backend.controller;

import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** รายการโปรดผ่าน HTTP + DB จริง: เวลาบันทึก ป้ายสเปก และเลิกทำหลังลบ — user ชั่วคราว ลบทิ้งตอนจบ */
@SpringBootTest
class FavoriteControllerTest {

    private static final String PASSWORD = "Passw0rd!123";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private MockMvc mvc;
    private User user;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String s = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User u = new User();
        u.setUsername("fav" + s);
        u.setEmail("fav" + s + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORD));
        user = userRepository.save(u);
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user.getUsername() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        token = JsonPath.read(body, "$.token");
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteById(user.getId());
    }

    private String call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String json) throws Exception {
        req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private Product notebook() {
        List<Product> list = productRepository.findAll().stream()
                .filter(p -> "Notebook".equals(p.getCategory()) && p.getSpecification() != null && p.getSpecification().contains("SSD"))
                .toList();
        assumeThat(list).as("ต้องมีโน้ตบุ๊กที่มีสเปก SSD ใน DB").isNotEmpty();
        return list.get(0);
    }

    @Test
    void favorites_includeSavedAtAndSpecHighlights() throws Exception {
        Product p = notebook();
        Instant before = Instant.now().minusSeconds(2);
        String body = call(post("/api/favorites"), "{\"productId\":" + p.getId() + "}");
        Instant savedAt = Instant.parse(JsonPath.read(body, "$[0].savedAt"));
        assertThat(savedAt).isBetween(before, Instant.now().plusSeconds(2));
        List<String> highlights = JsonPath.read(body, "$[0].highlights");
        assertThat(highlights).isNotEmpty().hasSizeLessThanOrEqualTo(3).doesNotContain("");
        // ฟิลด์เดิมของสินค้ายังอยู่ครบ (ปุ่มหัวใจ/ตัวเลข navbar ใช้ต่อได้)
        assertThat((Integer) JsonPath.read(body, "$[0].id")).isEqualTo(p.getId());
        assertThat((String) JsonPath.read(body, "$[0].productName")).isEqualTo(p.getProductName());
    }

    @Test
    void undoAfterRemove_restoresTheOriginalSavedTime() throws Exception {
        Product p = notebook();
        Instant original = Instant.now().minus(Duration.ofDays(3)).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        call(post("/api/favorites"), "{\"productId\":" + p.getId() + ",\"savedAt\":\"" + original + "\"}");
        call(delete("/api/favorites/" + p.getId()), null);
        assertThat((List<?>) JsonPath.read(call(get("/api/favorites"), null), "$")).isEmpty();

        String body = call(post("/api/favorites"), "{\"productId\":" + p.getId() + ",\"savedAt\":\"" + original + "\"}");
        assertThat(Instant.parse(JsonPath.read(body, "$[0].savedAt"))).isEqualTo(original);
    }

    @Test
    void savedAtInTheFuture_isIgnored() throws Exception {
        Product p = notebook();
        Instant future = Instant.now().plus(Duration.ofDays(30));
        String body = call(post("/api/favorites"), "{\"productId\":" + p.getId() + ",\"savedAt\":\"" + future + "\"}");
        assertThat(Instant.parse(JsonPath.read(body, "$[0].savedAt"))).isBefore(Instant.now().plusSeconds(2));
    }

    @Test
    void emptyList() throws Exception {
        assertThat((List<?>) JsonPath.read(call(get("/api/favorites"), null), "$")).isEmpty();
    }
}
