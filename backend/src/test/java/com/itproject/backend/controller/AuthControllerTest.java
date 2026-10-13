package com.itproject.backend.controller;

import com.itproject.backend.entity.User;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.RefreshTokenCookieFactory;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * login / refresh / logout ผ่าน security filter chain จริง + DB จริง (ต้องรัน migration 007 แล้ว)
 * สร้าง user ชั่วคราวชื่อสุ่มต่อเทสต์ แล้วลบทิ้งตอนจบ (refresh_token ลบตามด้วย ON DELETE CASCADE)
 */
@SpringBootTest
class AuthControllerTest {

    private static final String PASSWORD = "Passw0rd!x";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private MockMvc mvc;
    private User user;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        user = new User();
        user.setUsername("authtest" + suffix);
        user.setEmail("authtest" + suffix + "@example.com");
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setFullName("Auth Test");
        user = userRepository.save(user);
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteById(user.getId());
    }

    @Test
    void login_rememberMe_setsHttpOnlyRefreshCookieFor30Days() throws Exception {
        MvcResult result = login(user.getUsername(), PASSWORD, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.username").value(user.getUsername()))
                .andReturn();

        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .startsWith(RefreshTokenCookieFactory.COOKIE_NAME + "=")
                .contains("HttpOnly", "Secure", "SameSite=Lax", "Path=/api/auth", "Max-Age=2592000");
    }

    @Test
    void login_withoutRememberMe_setsSessionCookieWithoutExpiry() throws Exception {
        MvcResult result = login(user.getUsername(), PASSWORD, false)
                .andExpect(status().isOk())
                .andReturn();

        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("HttpOnly", "Secure").doesNotContain("Max-Age", "Expires");
    }

    @Test
    void login_wrongPassword_returns401WithThaiMessageAndNoCookie() throws Exception {
        login(user.getUsername(), "wrong-password", true)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("ชื่อผู้ใช้หรือรหัสผ่านไม่ถูกต้อง"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void login_unknownUser_returnsSame401Message() throws Exception {
        login("nouser" + UUID.randomUUID().toString().substring(0, 8), PASSWORD, false)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("ชื่อผู้ใช้หรือรหัสผ่านไม่ถูกต้อง"));
    }

    @Test
    void login_blankFields_returns400() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void refresh_withValidCookie_returnsNewAccessTokenThatWorksOnProtectedEndpoint() throws Exception {
        Cookie refreshCookie = refreshCookieFrom(login(user.getUsername(), PASSWORD, true).andReturn());

        MvcResult refreshed = mvc.perform(post("/api/auth/refresh").cookie(refreshCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.username").value(user.getUsername()))
                .andReturn();

        String token = com.jayway.jsonpath.JsonPath.read(refreshed.getResponse().getContentAsString(), "$.token");
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void refresh_withoutCookie_returns401() throws Exception {
        mvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refresh_withUnknownCookie_returns401AndClearsCookie() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(RefreshTokenCookieFactory.COOKIE_NAME, "not-a-real-token")))
                .andExpect(status().isUnauthorized())
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
    }

    @Test
    void logout_revokesRefreshTokenServerSideAndClearsCookie() throws Exception {
        Cookie refreshCookie = refreshCookieFrom(login(user.getUsername(), PASSWORD, true).andReturn());

        MvcResult logout = mvc.perform(post("/api/auth/logout").cookie(refreshCookie))
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(logout.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

        // cookie เดิมถูกขโมยไป/ค้างอยู่ก็ใช้ต่อไม่ได้แล้ว
        mvc.perform(post("/api/auth/refresh").cookie(refreshCookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpoint_withoutToken_returns401NotForbidden() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());
    }

    // ===== register =====

    @Test
    void register_success_returnsTokenAndLogsInWithRememberMeCookie() throws Exception {
        String name = "regtest" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        try {
            MvcResult result = register(name, name + "@example.com", PASSWORD, true)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.token").isNotEmpty())
                    .andExpect(jsonPath("$.username").value(name))
                    .andReturn();
            assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                    .contains("HttpOnly", "Max-Age=2592000");

            // ต้อง hash รหัสผ่าน ไม่เก็บตัวจริง
            User saved = userRepository.findByUsername(name).orElseThrow();
            assertThat(saved.getFullName()).isEqualTo(name);
            assertThat(saved.getPassword()).isNotEqualTo(PASSWORD);
            assertThat(passwordEncoder.matches(PASSWORD, saved.getPassword())).isTrue();
        } finally {
            userRepository.findByUsername(name).ifPresent(userRepository::delete);
        }
    }

    @Test
    void register_withoutRememberMe_setsSessionCookie() throws Exception {
        String name = "regtest" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        try {
            MvcResult result = register(name, name + "@example.com", PASSWORD, false)
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                    .contains("HttpOnly").doesNotContain("Max-Age");
        } finally {
            userRepository.findByUsername(name).ifPresent(userRepository::delete);
        }
    }

    @Test
    void register_withoutFullName_storesNull() throws Exception {
        String name = "regtest" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        try {
            mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"email\":\"%s@example.com\",\"password\":\"%s\"}",
                                    name, name, PASSWORD)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.username").value(name))
                    .andExpect(jsonPath("$.fullName").doesNotExist());
            assertThat(userRepository.findByUsername(name).orElseThrow().getFullName()).isNull();
        } finally {
            userRepository.findByUsername(name).ifPresent(userRepository::delete);
        }
    }

    @Test
    void register_duplicateEmail_returns409WithEmailField() throws Exception {
        register("other" + UUID.randomUUID().toString().substring(0, 8), user.getEmail(), PASSWORD, false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.field").value("email"))
                .andExpect(jsonPath("$.message").value("อีเมลนี้ถูกใช้แล้ว"));
    }

    @Test
    void register_duplicateUsername_returns409WithUsernameField() throws Exception {
        register(user.getUsername(), "fresh" + UUID.randomUUID().toString().substring(0, 8) + "@example.com", PASSWORD, false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.field").value("username"))
                .andExpect(jsonPath("$.message").value("ชื่อผู้ใช้นี้ถูกใช้แล้ว"));
    }

    @Test
    void register_invalidData_returns400AndCreatesNothing() throws Exception {
        register("ab", "not-an-email", "weak", false).andExpect(status().isBadRequest());           // สั้น/อีเมลผิด/รหัสอ่อน
        register("bad_name!", "x@example.com", PASSWORD, false).andExpect(status().isBadRequest()); // อักขระต้องห้าม
        register("validname1", "x@example.com", "Aa!" + "a".repeat(70), false)                      // เกิน 72 (BCrypt)
                .andExpect(status().isBadRequest());
        assertThat(userRepository.existsByUsername("validname1")).isFalse();
    }

    private org.springframework.test.web.servlet.ResultActions register(String username, String email, String password,
                                                                       boolean rememberMe) throws Exception {
        String body = String.format("{\"username\":\"%s\",\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"%s\",\"rememberMe\":%s}",
                username, email, password, username, rememberMe);
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private org.springframework.test.web.servlet.ResultActions login(String username, String password, boolean rememberMe)
            throws Exception {
        String body = String.format("{\"username\":\"%s\",\"password\":\"%s\",\"rememberMe\":%s}",
                username, password, rememberMe);
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Cookie refreshCookieFrom(MvcResult loginResult) {
        Cookie cookie = loginResult.getResponse().getCookie(RefreshTokenCookieFactory.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        return new Cookie(cookie.getName(), cookie.getValue());
    }
}
