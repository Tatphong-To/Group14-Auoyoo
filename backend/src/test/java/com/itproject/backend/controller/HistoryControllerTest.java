package com.itproject.backend.controller;

import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.UserActivity;
import com.itproject.backend.llm.OllamaClient;
import com.itproject.backend.repository.AiChatRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserActivityRepository;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.service.UserActivityService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * หน้า /history ผ่าน HTTP + DB จริง — mock แค่ OllamaClient (ไม่ต้องพึ่ง AI จริง)
 * user ชั่วคราวชื่อสุ่มต่อเทสต์ ลบทิ้งตอนจบ (user_activity ลบตามด้วย ON DELETE CASCADE)
 */
@SpringBootTest
class HistoryControllerTest {

    private static final String PASSWORD = "Passw0rd!123";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private UserActivityRepository activityRepository;
    @Autowired private AiChatRepository chatRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private UserActivityService activityService;
    @Autowired private PasswordEncoder passwordEncoder;
    @MockitoBean private OllamaClient ollamaClient;

    private MockMvc mvc;
    private final List<Long> createdUsers = new ArrayList<>();
    private User alice;
    private String aliceToken;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        alice = newUser("hist");
        aliceToken = login(alice);
    }

    @AfterEach
    void tearDown() {
        createdUsers.forEach(userRepository::deleteById);
        SecurityContextHolder.clearContext();
    }

    @Test
    void everyEndpointRequiresLogin() throws Exception {
        mvc.perform(get("/api/history").param("date", "2026-08-11")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/history/summary").param("date", "2026-08-11")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/history/days").param("month", "2026-08")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/history/views").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":1}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/history")).andExpect(status().isUnauthorized());
    }

    // ===================== บันทึก =====================

    @Test
    void aiSearch_whileLoggedIn_isRecordedWithCategoryAndBudget_andNotDuplicatedWithinAMinute() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");
        String message = "โน้ตบุ๊กเล่นเกม งบไม่เกิน 30,000";
        for (int i = 0; i < 2; i++) {
            authed(post("/api/recommend/query"), aliceToken, "{\"message\":\"" + message + "\"}").andExpect(status().isOk());
        }

        List<UserActivity> rows = rowsOf(alice);
        assertThat(rows).hasSize(1);
        UserActivity row = rows.get(0);
        assertThat(row.getType()).isEqualTo(UserActivity.Type.SEARCH);
        assertThat(row.getSource()).isEqualTo(UserActivity.Source.AI);
        assertThat(row.getQueryText()).isEqualTo(message);
        assertThat(row.getCategory()).isEqualTo("Notebook");
        assertThat(row.getBudgetMax()).isEqualByComparingTo("30000");
        assertThat(row.getPrice()).isEqualByComparingTo("30000");

        authed(get("/api/history/summary").param("date", today().toString()), aliceToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[0].key").value("Notebook"))
                .andExpect(jsonPath("$.categories[0].label").value("โน้ตบุ๊ก"))
                .andExpect(jsonPath("$.categories[0].percent").value(100))
                .andExpect(jsonPath("$.priceRanges[0].key").value("20K_40K"));
    }

    @Test
    void aiSearch_withoutLogin_isNotRecorded() {
        SecurityContextHolder.clearContext();
        String message = "ไม่ได้ล็อกอิน " + UUID.randomUUID();
        activityService.recordAiSearch(message, null);
        assertThat(activityRepository.findAll()).noneMatch(a -> message.equals(a.getQueryText()));
    }

    @Test
    void categorySearch_isRecordedWithACategory() throws Exception {
        authed(post("/api/history/searches"), aliceToken, "{\"query\":\"  เมาส์   ไร้สาย \"}").andExpect(status().isNoContent());
        List<UserActivity> rows = rowsOf(alice);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getSource()).isEqualTo(UserActivity.Source.CATEGORY);
        assertThat(rows.get(0).getQueryText()).isEqualTo("เมาส์ ไร้สาย");
        assertThat(rows.get(0).getCategory()).isEqualTo("Mouse");

        authed(post("/api/history/searches"), aliceToken, "{\"query\":\"  \"}").andExpect(status().isBadRequest());
    }

    @Test
    void productView_isRecordedWithNameCategoryPrice_andOncePer30Minutes() throws Exception {
        Product product = anyProduct();
        for (int i = 0; i < 2; i++) {
            authed(post("/api/history/views"), aliceToken, "{\"productId\":" + product.getId() + "}").andExpect(status().isNoContent());
        }
        List<UserActivity> rows = rowsOf(alice);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getType()).isEqualTo(UserActivity.Type.VIEW);
        assertThat(rows.get(0).getProductName()).isEqualTo(product.getProductName());
        assertThat(rows.get(0).getCategory()).isEqualTo(product.getCategory());

        String body = authed(get("/api/history").param("date", today().toString()), aliceToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].type").value("VIEW"))
                .andExpect(jsonPath("$.items[0].title").value(product.getProductName()))
                .andExpect(jsonPath("$.items[0].productId").value(product.getId()))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat((String) JsonPath.read(body, "$.items[0].time")).matches("\\d{2}:\\d{2}");
    }

    @Test
    void compare_isRecordedAsSearchWithIdsAndNames_andOncePer30Minutes() throws Exception {
        List<Product> two = productRepository.findAll(PageRequest.of(0, 2)).getContent();
        String ids = two.get(0).getId() + "," + two.get(1).getId();
        for (int i = 0; i < 2; i++) {
            authed(post("/api/history/compares"), aliceToken, "{\"productIds\":[" + ids + "]}").andExpect(status().isNoContent());
        }
        List<UserActivity> rows = rowsOf(alice);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getSource()).isEqualTo(UserActivity.Source.COMPARE);

        authed(get("/api/history").param("date", today().toString()), aliceToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("SEARCH"))
                .andExpect(jsonPath("$.items[0].source").value("COMPARE"))
                .andExpect(jsonPath("$.items[0].title").value("เปรียบเทียบ 2 รายการ"))
                .andExpect(jsonPath("$.items[0].compareIds[0]").value(two.get(0).getId()))
                .andExpect(jsonPath("$.items[0].compareIds[1]").value(two.get(1).getId()))
                .andExpect(jsonPath("$.items[0].detail").value(two.get(0).getProductName() + " / " + two.get(1).getProductName()));
    }

    @Test
    void compare_needsLogin_andAtLeastTwoProducts() throws Exception {
        mvc.perform(post("/api/history/compares").contentType(MediaType.APPLICATION_JSON).content("{\"productIds\":[1,2]}"))
                .andExpect(status().isUnauthorized());
        authed(post("/api/history/compares"), aliceToken, "{\"productIds\":[1]}").andExpect(status().isBadRequest());
    }

    // ===================== อ่าน =====================

    @Test
    void daysAreSplitInThaiTime_andItemsAreSortedByTime() throws Exception {
        // 10 ส.ค. 17:30 UTC = 11 ส.ค. 00:30 เวลาไทย
        save(alice, UserActivity.Type.SEARCH, "หลังเที่ยงคืนไทย", null, null, Instant.parse("2026-08-10T17:30:00Z"));
        save(alice, UserActivity.Type.SEARCH, "ก่อนเที่ยงคืนไทย", null, null, Instant.parse("2026-08-10T16:59:00Z"));
        save(alice, UserActivity.Type.VIEW, "สินค้าเย็น", "Mouse", null, Instant.parse("2026-08-11T12:00:00Z"));

        authed(get("/api/history").param("date", "2026-08-11"), aliceToken, "")
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].title").value("หลังเที่ยงคืนไทย"))
                .andExpect(jsonPath("$.items[0].time").value("00:30"))
                .andExpect(jsonPath("$.items[1].title").value("สินค้าเย็น"))
                .andExpect(jsonPath("$.items[1].time").value("19:00"));
        authed(get("/api/history").param("date", "2026-08-10"), aliceToken, "")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].time").value("23:59"));
        authed(get("/api/history/days").param("month", "2026-08"), aliceToken, "")
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0]").value("2026-08-10"))
                .andExpect(jsonPath("$[1]").value("2026-08-11"));
    }

    @Test
    void filterByType() throws Exception {
        save(alice, UserActivity.Type.SEARCH, "คำค้น", null, null, Instant.parse("2026-08-11T03:00:00Z"));
        save(alice, UserActivity.Type.VIEW, "สินค้า", "Mouse", null, Instant.parse("2026-08-11T04:00:00Z"));

        authed(get("/api/history").param("date", "2026-08-11").param("type", "search"), aliceToken, "")
                .andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].type").value("SEARCH"));
        authed(get("/api/history").param("date", "2026-08-11").param("type", "view"), aliceToken, "")
                .andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].type").value("VIEW"));
        authed(get("/api/history").param("date", "2026-08-11"), aliceToken, "")
                .andExpect(jsonPath("$.items.length()").value(2));
        authed(get("/api/history").param("date", "2026-08-11").param("type", "bogus"), aliceToken, "")
                .andExpect(status().isBadRequest());
    }

    @Test
    void summary_range7vs30_countsOnlyDaysInsideTheWindow_andPercentagesAddUp() throws Exception {
        LocalDate to = LocalDate.parse("2026-08-11");
        save(alice, UserActivity.Type.VIEW, "a", "Notebook", "35000", Instant.parse("2026-08-11T05:00:00Z"));
        save(alice, UserActivity.Type.VIEW, "b", "Notebook", "15000", Instant.parse("2026-08-08T05:00:00Z"));
        save(alice, UserActivity.Type.SEARCH, "c", "Mouse", null, Instant.parse("2026-08-05T05:00:00Z"));   // วันแรกของช่วง 7 วัน
        save(alice, UserActivity.Type.VIEW, "d", "Keyboard", "800", Instant.parse("2026-07-20T05:00:00Z")); // อยู่ใน 30 วันเท่านั้น
        save(alice, UserActivity.Type.VIEW, "e", "Keyboard", "800", Instant.parse("2026-08-12T05:00:00Z")); // หลังวันที่เลือก

        authed(get("/api/history/summary").param("date", to.toString()).param("range", "7"), aliceToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-08-05"))
                .andExpect(jsonPath("$.to").value("2026-08-11"))
                .andExpect(jsonPath("$.categoryTotal").value(3))
                .andExpect(jsonPath("$.categories[0].key").value("Notebook"))
                .andExpect(jsonPath("$.categories[0].percent").value(67))
                .andExpect(jsonPath("$.categories[1].percent").value(33))
                .andExpect(jsonPath("$.priceTotal").value(2))
                .andExpect(jsonPath("$.priceRanges[0].key").value("10K_20K"))
                .andExpect(jsonPath("$.priceRanges[1].key").value("20K_40K"));

        authed(get("/api/history/summary").param("date", to.toString()).param("range", "30"), aliceToken, "")
                .andExpect(jsonPath("$.from").value("2026-07-13"))
                .andExpect(jsonPath("$.categoryTotal").value(4))
                .andExpect(jsonPath("$.priceTotal").value(3))
                .andExpect(jsonPath("$.priceRanges[0].key").value("UNDER_10K"));

        authed(get("/api/history/summary").param("date", to.toString()).param("range", "14"), aliceToken, "")
                .andExpect(status().isBadRequest());
    }

    @Test
    void summary_keepsHeadphonesAndSpeakersSeparate_withMenuLabels() throws Exception {
        save(alice, UserActivity.Type.VIEW, "หูฟัง 1", "Headphone", null, Instant.parse("2026-08-11T03:00:00Z"));
        save(alice, UserActivity.Type.VIEW, "หูฟัง 2", "Headphone", null, Instant.parse("2026-08-11T03:30:00Z"));
        save(alice, UserActivity.Type.VIEW, "ลำโพง", "Speaker", null, Instant.parse("2026-08-11T04:00:00Z"));

        authed(get("/api/history/summary").param("date", "2026-08-11"), aliceToken, "")
                .andExpect(jsonPath("$.categories.length()").value(2))
                .andExpect(jsonPath("$.categories[0].key").value("Headphone"))
                .andExpect(jsonPath("$.categories[0].label").value("หูฟัง"))
                .andExpect(jsonPath("$.categories[0].percent").value(67))
                .andExpect(jsonPath("$.categories[1].label").value("ลำโพง"));
    }

    @Test
    void noData_emptyListAndEmptyCharts() throws Exception {
        authed(get("/api/history").param("date", "2026-08-11"), aliceToken, "")
                .andExpect(jsonPath("$.items.length()").value(0));
        authed(get("/api/history/summary").param("date", "2026-08-11"), aliceToken, "")
                .andExpect(jsonPath("$.categoryTotal").value(0))
                .andExpect(jsonPath("$.categories.length()").value(0))
                .andExpect(jsonPath("$.priceRanges.length()").value(0));
    }

    // ===================== เฉพาะของตัวเอง / ลบ =====================

    @Test
    void usersSeeAndDeleteOnlyTheirOwnHistory() throws Exception {
        User bob = newUser("hbob");
        String bobToken = login(bob);
        UserActivity alices = save(alice, UserActivity.Type.SEARCH, "ของ alice", null, null, Instant.parse("2026-08-11T03:00:00Z"));
        save(bob, UserActivity.Type.SEARCH, "ของ bob", null, null, Instant.parse("2026-08-11T03:00:00Z"));

        authed(get("/api/history").param("date", "2026-08-11"), bobToken, "")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value("ของ bob"));
        authed(delete("/api/history/" + alices.getId()), bobToken, "").andExpect(status().isNotFound());
        authed(delete("/api/history"), bobToken, "").andExpect(status().isNoContent());

        assertThat(activityRepository.findById(alices.getId())).isPresent();
        assertThat(rowsOf(bob)).isEmpty();
    }

    @Test
    void deleteOne_thenDeleteAll_updateListAndSummary() throws Exception {
        UserActivity first = save(alice, UserActivity.Type.VIEW, "a", "Notebook", "35000", Instant.parse("2026-08-11T03:00:00Z"));
        save(alice, UserActivity.Type.VIEW, "b", "Mouse", "500", Instant.parse("2026-08-11T04:00:00Z"));
        save(alice, UserActivity.Type.SEARCH, "c", "Mouse", null, Instant.parse("2026-08-11T05:00:00Z"));

        authed(delete("/api/history/" + first.getId()), aliceToken, "").andExpect(status().isNoContent());
        authed(get("/api/history/summary").param("date", "2026-08-11"), aliceToken, "")
                .andExpect(jsonPath("$.categories.length()").value(1))
                .andExpect(jsonPath("$.categories[0].key").value("Mouse"))
                .andExpect(jsonPath("$.categories[0].percent").value(100));

        authed(delete("/api/history"), aliceToken, "").andExpect(status().isNoContent());
        authed(get("/api/history").param("date", "2026-08-11"), aliceToken, "")
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    // ===================== บทสนทนากับ AI (อ่านอย่างเดียว) =====================

    @Test
    void aiChat_isStoredWithAnswersAndProducts_shownAsOneItem_andReadableByOwnerOnly() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");
        String chatKey = UUID.randomUUID().toString();
        authed(post("/api/recommend/query"), aliceToken,
                "{\"message\":\"โน้ตบุ๊ก งบไม่เกิน 30000\",\"chatId\":\"" + chatKey + "\"}").andExpect(status().isOk());
        authed(post("/api/recommend/query"), aliceToken,
                "{\"message\":\"ถูกกว่านี้\",\"chatId\":\"" + chatKey + "\"}").andExpect(status().isOk());

        List<UserActivity> rows = rowsOf(alice);
        assertThat(rows).hasSize(2);
        Long chatId = rows.get(0).getChatId();
        assertThat(chatId).isNotNull();
        assertThat(rows).allSatisfy(r -> assertThat(r.getChatId()).isEqualTo(chatId));

        authed(get("/api/history").param("date", today().toString()), aliceToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value("โน้ตบุ๊ก งบไม่เกิน 30000"))
                .andExpect(jsonPath("$.items[0].chatId").value(chatId))
                .andExpect(jsonPath("$.items[0].questionCount").value(2));

        authed(get("/api/history/chats/" + chatId), aliceToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(4))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.messages[0].text").value("โน้ตบุ๊ก งบไม่เกิน 30000"))
                .andExpect(jsonPath("$.messages[1].role").value("bot"))
                .andExpect(jsonPath("$.messages[2].text").value("ถูกกว่านี้"));

        User bob = newUser("hist");
        String bobToken = login(bob);
        authed(get("/api/history/chats/" + chatId), bobToken, "").andExpect(status().isNotFound());
        mvc.perform(get("/api/history/chats/" + chatId)).andExpect(status().isUnauthorized());
    }

    @Test
    void aiChat_guestIsNotStored() throws Exception {
        String chatKey = UUID.randomUUID().toString();
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");
        mvc.perform(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"เมาส์\",\"chatId\":\"" + chatKey + "\"}"))
                .andExpect(status().isOk());
        assertThat(chatRepository.findAll()).noneMatch(c -> chatKey.equals(c.getClientKey()));
    }

    @Test
    void deletingAChatItem_removesTheChatAndAllItsQuestions() throws Exception {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบายจาก AI");
        String chatKey = UUID.randomUUID().toString();
        for (String m : List.of("หูฟัง", "งบไม่เกิน 2000")) {
            authed(post("/api/recommend/query"), aliceToken, "{\"message\":\"" + m + "\",\"chatId\":\"" + chatKey + "\"}")
                    .andExpect(status().isOk());
        }
        List<UserActivity> rows = rowsOf(alice);
        Long chatId = rows.get(0).getChatId();

        authed(delete("/api/history/" + rows.get(0).getId()), aliceToken, "").andExpect(status().isNoContent());

        assertThat(rowsOf(alice)).isEmpty();
        authed(get("/api/history/chats/" + chatId), aliceToken, "").andExpect(status().isNotFound());
    }

    // ===================== ช่วย =====================

    private static LocalDate today() {
        return LocalDate.now(UserActivityService.ZONE);
    }

    private Product anyProduct() {
        List<Product> products = productRepository.findAll(PageRequest.of(0, 1)).getContent();
        assumeThat(products).as("ต้องมีสินค้าใน DB").isNotEmpty();
        return products.get(0);
    }

    private List<UserActivity> rowsOf(User user) {
        return activityRepository.findAll().stream().filter(a -> a.getUserId().equals(user.getId())).toList();
    }

    private UserActivity save(User user, UserActivity.Type type, String title, String category, String price, Instant at) {
        UserActivity a = new UserActivity();
        a.setUserId(user.getId());
        a.setType(type);
        a.setSource(type == UserActivity.Type.SEARCH ? UserActivity.Source.AI : UserActivity.Source.PRODUCT);
        if (type == UserActivity.Type.SEARCH) {
            a.setQueryText(title);
        } else {
            a.setProductName(title);
        }
        a.setCategory(category);
        a.setPrice(price == null ? null : new BigDecimal(price));
        a.setCreatedAt(at);
        return activityRepository.save(a);
    }

    private User newUser(String prefix) {
        String s = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User u = new User();
        u.setUsername(prefix + s);
        u.setEmail(prefix + s + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORD));
        u = userRepository.save(u);
        createdUsers.add(u.getId());
        return u;
    }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user.getUsername() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private ResultActions authed(MockHttpServletRequestBuilder req, String token, String json) throws Exception {
        req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (!json.isEmpty()) {
            req.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mvc.perform(req);
    }
}
