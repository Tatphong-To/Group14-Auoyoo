package com.itproject.backend.controller;

import com.itproject.backend.entity.User;
import com.itproject.backend.repository.FavoriteRepository;
import com.itproject.backend.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TC-SEC-004: ผู้ใช้ B ดู/ลบรายการโปรดของ A ไม่ได้ — /api/favorites ผูกกับผู้ใช้จาก token เสมอ ไม่มี id ของคนอื่นให้ระบุ
 * TC-FAV-001: เพิ่มสินค้าเดิมซ้ำ = ผลเหมือนเดิม ไม่มีแถวซ้ำ (FavoriteService.addFavorite เช็ก existsByUserIdAndProductId)
 * ใช้สินค้าที่มีอยู่ใน DB ทดสอบตัวไหนก็ได้ (อ่านอย่างเดียว) — user A/B ชั่วคราว ลบทิ้งตอนจบ (favorites ลบตาม ON DELETE CASCADE)
 */
@SpringBootTest
class FavoriteOwnershipTest {

    private static final String PASSWORD = "Passw0rd!123";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private FavoriteRepository favoriteRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;
    private User userA;
    private User userB;
    private String tokenA;
    private String tokenB;
    private int productId;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        List<Integer> ids = jdbc.queryForList("SELECT id FROM products ORDER BY id LIMIT 1", Integer.class);
        if (ids.isEmpty()) {
            throw new IllegalStateException("ต้องมีสินค้าอย่างน้อย 1 ชิ้นใน DB ทดสอบ");
        }
        productId = ids.get(0);
        userA = createUser("favownA");
        userB = createUser("favownB");
        tokenA = login(userA);
        tokenB = login(userB);
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteById(userA.getId());
        userRepository.deleteById(userB.getId());
    }

    // TC-SEC-004
    @Test
    void userB_cannotSeeOrRemoveFavoritesOfUserA() throws Exception {
        call(post("/api/favorites"), tokenA, "{\"productId\":" + productId + "}");
        assertThat(favoriteIds(call(get("/api/favorites"), tokenA, null))).containsExactly(productId);

        // B ไม่เห็นของ A
        assertThat(favoriteIds(call(get("/api/favorites"), tokenB, null))).isEmpty();

        // B สั่งลบสินค้าเดียวกัน -> กระทบแค่รายการของ B เอง (ว่าง) ของ A ยังอยู่
        assertThat(favoriteIds(call(delete("/api/favorites/" + productId), tokenB, null))).isEmpty();
        assertThat(favoriteIds(call(get("/api/favorites"), tokenA, null))).containsExactly(productId);
        assertThat(favoriteRepository.existsByUserIdAndProductId(userA.getId(), productId)).isTrue();

        // ไม่มี token -> ไม่ได้ข้อมูลใคร
        mvc.perform(get("/api/favorites")).andExpect(status().isUnauthorized());
    }

    // TC-FAV-001
    @Test
    void addingTheSameProductTwice_keepsOneRow() throws Exception {
        List<Integer> first = favoriteIds(call(post("/api/favorites"), tokenA, "{\"productId\":" + productId + "}"));
        List<Integer> second = favoriteIds(call(post("/api/favorites"), tokenA, "{\"productId\":" + productId + "}"));

        assertThat(first).containsExactly(productId);
        assertThat(second).containsExactly(productId);
        assertThat(favoriteRepository.findByUserIdOrderByCreatedAtDesc(userA.getId())).hasSize(1);
    }

    private User createUser(String prefix) {
        String s = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User u = new User();
        u.setUsername(prefix + s);
        u.setEmail(prefix + s + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORD));
        return userRepository.save(u);
    }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user.getUsername() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private String call(MockHttpServletRequestBuilder req, String token, String json) throws Exception {
        req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static List<Integer> favoriteIds(String body) {
        return JsonPath.read(body, "$[*].id");
    }
}
