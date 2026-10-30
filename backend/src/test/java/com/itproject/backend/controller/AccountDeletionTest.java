package com.itproject.backend.controller;

import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.RefreshTokenCookieFactory;
import com.itproject.backend.service.EmailService;
import com.itproject.backend.storage.AvatarStorage;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ลบบัญชี (POST /api/users/me/delete) ผ่าน security filter chain จริง + DB จริง
 * ข้อมูลทุกตารางที่ผูกกับผู้ใช้ใส่ด้วย SQL ตรง ๆ แล้วนับจาก DB หลังลบ (ไม่ใช่ผ่าน JPA cache)
 * อีเมล (EmailService) และ Cloudinary (AvatarStorage) เป็น mock — ไม่ส่งจริง/ไม่ลบจริง
 */
@SpringBootTest
class AccountDeletionTest {

    private static final String PASSWORD = "Passw0rd!x";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private EmailService emailService;
    @MockitoBean private AvatarStorage avatarStorage;

    private MockMvc mvc;
    private final List<Long> createdUserIds = new ArrayList<>();
    private int productId;

    record Session(String access, Cookie refresh) {}

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        productId = jdbc.queryForObject("SELECT min(id) FROM products", Integer.class);
    }

    @AfterEach
    void tearDown() {
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
    }

    @Test
    void passwordUser_deletesAccountAndEveryRowTiedToIt_andNothingOfOtherUsers() throws Exception {
        User user = passwordUser();
        User other = passwordUser();
        Session session = login(user);
        seedEverything(user.getId());
        seedEverything(other.getId());
        mvc.perform(post("/api/users/me/password/code").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk()); // แถว verification_code ค้างอยู่ด้วย
        Map<String, Integer> otherBefore = rowsOf(other.getId());

        MvcResult result = delete(session, "{\"confirmation\":\"ลบบัญชี\",\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isNoContent()).andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .startsWith(RefreshTokenCookieFactory.COOKIE_NAME + "=").contains("Max-Age=0");
        assertThat(userRepository.findById(user.getId())).isEmpty();
        assertThat(rowsOf(user.getId())).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
        assertThat(orphanChatMessages()).isZero();
        assertThat(rowsOf(other.getId())).isEqualTo(otherBefore);
        // ผู้ใช้อีกคนมีข้อมูลจริงให้เทียบ (เขาไม่ได้ล็อกอิน/ขอรหัส จึงไม่มี refresh_token / verification_code)
        assertThat(otherBefore).containsEntry("users", 1).containsEntry("favorites", 1).containsEntry("user_activity", 2)
                .containsEntry("ai_chat", 1).containsEntry("ai_chat_message", 2);
    }

    @Test
    void afterDeletion_oldAccessTokenAndRefreshCookieStopWorkingImmediately() throws Exception {
        User user = passwordUser();
        Session session = login(user);
        Session otherDevice = login(user);

        delete(session, "{\"confirmation\":\"ลบบัญชี\",\"password\":\"" + PASSWORD + "\"}").andExpect(status().isNoContent());

        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(otherDevice))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(otherDevice.refresh())).andExpect(status().isUnauthorized());
        login(user.getUsername(), PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPassword_deletesNothing_andRepeatedGuessesAreRateLimited() throws Exception {
        User user = passwordUser();
        Session session = login(user);
        seedEverything(user.getId());
        Map<String, Integer> before = rowsOf(user.getId());

        delete(session, "{\"confirmation\":\"ลบบัญชี\",\"password\":\"wrong-password\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WRONG_PASSWORD"))
                .andExpect(jsonPath("$.attemptsLeft").value(4));
        for (int i = 0; i < 4; i++) {
            delete(session, "{\"confirmation\":\"ลบบัญชี\",\"password\":\"wrong-password\"}").andExpect(status().isBadRequest());
        }
        // ผิดครบ 5 ครั้ง -> แม้รหัสถูกก็ยังลบไม่ได้จนกว่าจะพ้นเวลา
        delete(session, "{\"confirmation\":\"ลบบัญชี\",\"password\":\"" + PASSWORD + "\"}").andExpect(status().isTooManyRequests());

        assertThat(userRepository.findById(user.getId())).isPresent();
        assertThat(rowsOf(user.getId())).isEqualTo(before);
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session))).andExpect(status().isOk());
    }

    @Test
    void confirmationWordMustMatch() throws Exception {
        User user = passwordUser();
        Session session = login(user);

        delete(session, "{\"confirmation\":\"ลบ\",\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONFIRMATION_MISMATCH"));
        delete(session, "{\"password\":\"" + PASSWORD + "\"}").andExpect(status().isBadRequest());
        assertThat(userRepository.findById(user.getId())).isPresent();
    }

    @Test
    void googleUserWithoutPassword_confirmsWithEmailCode_wrongCodeDeletesNothing() throws Exception {
        User user = passwordUser();
        user.setPassword(null);
        user.setGoogleSub("sub-delete-" + UUID.randomUUID());
        userRepository.save(user);
        Session session = sessionFromRefresh(user);
        seedEverything(user.getId());

        delete(session, "{\"confirmation\":\"ลบบัญชี\",\"password\":\"anything\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CODE"));

        mvc.perform(post("/api/users/me/delete/code").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentTo").value(user.getEmail()));
        String code = capturedCode(user.getEmail());

        delete(session, "{\"confirmation\":\"ลบบัญชี\",\"code\":\"" + wrong(code) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CODE"))
                .andExpect(jsonPath("$.attemptsLeft").value(4));
        assertThat(userRepository.findById(user.getId())).isPresent();

        delete(session, "{\"confirmation\":\"ลบบัญชี\",\"code\":\"" + code + "\"}").andExpect(status().isNoContent());
        assertThat(userRepository.findById(user.getId())).isEmpty();
        assertThat(rowsOf(user.getId())).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
    }

    @Test
    void passwordUser_cannotAskForEmailCodeInsteadOfPassword() throws Exception {
        Session session = login(passwordUser());
        mvc.perform(post("/api/users/me/delete/code").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_REQUIRED"));
    }

    @Test
    void sameEmailAndUsernameCanRegisterAgainAfterDeletion() throws Exception {
        User user = passwordUser();
        delete(login(user), "{\"confirmation\":\"ลบบัญชี\",\"password\":\"" + PASSWORD + "\"}").andExpect(status().isNoContent());

        String body = String.format("{\"username\":\"%s\",\"email\":\"%s\",\"password\":\"%s\",\"rememberMe\":false}",
                user.getUsername(), user.getEmail(), PASSWORD);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        userRepository.findByUsername(user.getUsername()).ifPresent(u -> createdUserIds.add(u.getId()));
    }

    @Test
    void cloudinaryAvatarIsDeletedAfterCommit_andAFailureThereDoesNotStopTheDeletion() throws Exception {
        User user = passwordUser();
        user.setAvatarUrl("https://res.cloudinary.example/avatar.png");
        user.setAvatarPublicId("auoyoo/avatars/test-" + user.getId());
        userRepository.save(user);
        doThrow(new RuntimeException("cloudinary down")).when(avatarStorage).delete("auoyoo/avatars/test-" + user.getId());

        delete(login(user), "{\"confirmation\":\"ลบบัญชี\",\"password\":\"" + PASSWORD + "\"}").andExpect(status().isNoContent());

        verify(avatarStorage).delete("auoyoo/avatars/test-" + user.getId());
        assertThat(userRepository.findById(user.getId())).isEmpty();
    }

    @Test
    void lastAdminCannotBeDeleted() throws Exception {
        assertThat(userRepository.countByRole("ADMIN")).as("test DB ไม่มีแอดมินอื่น").isZero();
        User admin = passwordUser();
        admin.setRole("ADMIN");
        userRepository.save(admin);

        delete(login(admin), "{\"confirmation\":\"ลบบัญชี\",\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_ADMIN"));
        assertThat(userRepository.findById(admin.getId())).isPresent();
        verify(avatarStorage, never()).delete(org.mockito.ArgumentMatchers.anyString());
    }

    // ===================== ช่วย =====================

    private User passwordUser() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User user = new User();
        user.setUsername("deltest" + suffix);
        user.setEmail("deltest" + suffix + "@example.com");
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user = userRepository.save(user);
        createdUserIds.add(user.getId());
        return user;
    }

    /** ใส่ข้อมูลทุกแบบที่ผูกกับผู้ใช้: รายการโปรด ประวัติ (ค้นหา+ดูสินค้า) แชท AI + ข้อความ */
    private void seedEverything(long userId) {
        jdbc.update("INSERT INTO favorites (user_id, product_id, created_at) VALUES (?, ?, NOW())", userId, productId);
        Long chatId = jdbc.queryForObject(
                "INSERT INTO ai_chat (user_id, client_key) VALUES (?, ?) RETURNING id", Long.class, userId, UUID.randomUUID().toString());
        jdbc.update("INSERT INTO ai_chat_message (chat_id, role, text) VALUES (?, 'USER', 'ขอโน้ตบุ๊ก'), (?, 'BOT', 'แนะนำ')", chatId, chatId);
        jdbc.update("INSERT INTO user_activity (user_id, type, source, query_text, chat_id, created_at) VALUES (?, 'SEARCH', 'AI', 'ขอโน้ตบุ๊ก', ?, NOW())",
                userId, chatId);
        jdbc.update("INSERT INTO user_activity (user_id, type, source, product_id, created_at) VALUES (?, 'VIEW', 'PRODUCT', ?, NOW())",
                userId, productId);
    }

    /** จำนวนแถวของผู้ใช้ในทุกตารางที่ผูกกัน (ai_chat_message นับผ่าน ai_chat ของผู้ใช้) */
    private Map<String, Integer> rowsOf(long userId) {
        String sql = """
                SELECT (SELECT count(*) FROM users WHERE id = ?) AS users,
                       (SELECT count(*) FROM favorites WHERE user_id = ?) AS favorites,
                       (SELECT count(*) FROM refresh_token WHERE user_id = ?) AS refresh_token,
                       (SELECT count(*) FROM verification_code WHERE user_id = ?) AS verification_code,
                       (SELECT count(*) FROM user_activity WHERE user_id = ?) AS user_activity,
                       (SELECT count(*) FROM ai_chat WHERE user_id = ?) AS ai_chat,
                       (SELECT count(*) FROM ai_chat_message m WHERE m.chat_id IN (SELECT id FROM ai_chat WHERE user_id = ?)) AS ai_chat_message
                """;
        Map<String, Object> row = jdbc.queryForMap(sql, userId, userId, userId, userId, userId, userId, userId);
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        row.forEach((k, v) -> counts.put(k, ((Number) v).intValue()));
        return counts;
    }

    /** ข้อความแชทที่แชทแม่หายไปแล้ว — ต้องไม่มีค้าง (ลบแชทแล้วข้อความต้องหายตาม) */
    private int orphanChatMessages() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM ai_chat_message m WHERE NOT EXISTS (SELECT 1 FROM ai_chat c WHERE c.id = m.chat_id)", Integer.class);
    }

    private Session login(User user) throws Exception {
        MvcResult result = login(user.getUsername(), PASSWORD).andExpect(status().isOk()).andReturn();
        return session(result);
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\",\"rememberMe\":true}"));
    }

    /** ผู้ใช้ไม่มีรหัสผ่าน (Google) ล็อกอินด้วยรหัสไม่ได้ -> ออก session ให้ตรงจาก refresh token ของระบบ */
    private Session sessionFromRefresh(User user) throws Exception {
        String refresh = context.getBean(com.itproject.backend.service.RefreshTokenService.class).issue(user, true);
        Cookie cookie = new Cookie(RefreshTokenCookieFactory.COOKIE_NAME, refresh);
        MvcResult result = mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isOk()).andReturn();
        return new Session(JsonPath.read(result.getResponse().getContentAsString(), "$.token"), cookie);
    }

    private static Session session(MvcResult result) throws Exception {
        Cookie cookie = result.getResponse().getCookie(RefreshTokenCookieFactory.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        return new Session(JsonPath.read(result.getResponse().getContentAsString(), "$.token"),
                new Cookie(cookie.getName(), cookie.getValue()));
    }

    private ResultActions delete(Session session, String body) throws Exception {
        return mvc.perform(post("/api/users/me/delete").header(HttpHeaders.AUTHORIZATION, bearer(session))
                .cookie(session.refresh()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String bearer(Session session) {
        return "Bearer " + session.access();
    }

    private String capturedCode(String to) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(emailService, timeout(3000).atLeastOnce()).sendVerificationCode(eq(to), code.capture(), anyLong(), eq(Purpose.ACCOUNT_DELETE));
        return code.getValue();
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }
}
