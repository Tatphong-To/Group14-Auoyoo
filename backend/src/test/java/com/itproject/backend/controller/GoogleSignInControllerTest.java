package com.itproject.backend.controller;

import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.GoogleSignInVerifier;
import com.itproject.backend.security.GoogleSignInVerifier.GoogleIdentity;
import com.itproject.backend.security.RefreshTokenCookieFactory;
import com.itproject.backend.service.EmailService;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/auth/google ผ่าน security filter chain จริง + DB จริง (ต้องรัน migration 017 แล้ว)
 * GoogleSignInVerifier ถูกแทนด้วย mock (การตรวจ token กับ Google จริงเทสต์แยกใน GoogleSignInVerifierTest)
 * user ที่สร้างระหว่างเทสต์ลบทิ้งตอนจบ (refresh_token ลบตามด้วย ON DELETE CASCADE)
 */
@SpringBootTest
class GoogleSignInControllerTest {

    private static final String PASSWORD = "Passw0rd!x";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @MockitoBean private GoogleSignInVerifier googleVerifier;
    @MockitoBean private EmailService emailService;

    private MockMvc mvc;
    private String suffix;
    private final List<String> createdEmails = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    @AfterEach
    void tearDown() {
        createdEmails.forEach(email -> userRepository.findByEmailIgnoreCase(email).forEach(userRepository::delete));
    }

    @Test
    void newGoogleUser_getsAccountWithoutPassword_sessionLikeNormalLogin_andProfileWorks() throws Exception {
        String email = "g.new." + suffix + "@gmail.com";
        googleSays("sub-new-" + suffix, email, true, "Ploy Test");

        MvcResult result = google(true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.username").value("gnew" + suffix))
                .andExpect(jsonPath("$.fullName").value("Ploy Test"))
                .andExpect(jsonPath("$.googleLinked").doesNotExist()) // บัญชีใหม่ ไม่ใช่การผูกบัญชีเดิม
                .andReturn();
        // cookie แบบเดียวกับ /login (Remember me = 30 วัน)
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .startsWith(RefreshTokenCookieFactory.COOKIE_NAME + "=").contains("HttpOnly", "Secure", "Path=/api/auth", "Max-Age=2592000");

        User created = userRepository.findByEmailIgnoreCase(email).get(0);
        assertThat(created.getPassword()).isNull();
        assertThat(created.getGoogleSub()).isEqualTo("sub-new-" + suffix);

        // หน้าโปรไฟล์ใช้ได้ และบอกว่ายังไม่มีรหัสผ่าน
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token(result)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.hasPassword").value(false));
        // refresh / logout ทำงานเหมือนเดิม
        Cookie refresh = refreshCookie(result);
        mvc.perform(post("/api/auth/refresh").cookie(refresh)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout").cookie(refresh)).andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/refresh").cookie(refresh)).andExpect(status().isUnauthorized());
    }

    @Test
    void googleOnlyUser_cannotLoginWithAnyPassword_butCanSetOneThroughTheExistingPasswordChangeFlow() throws Exception {
        String email = "g.setpw." + suffix + "@gmail.com";
        googleSays("sub-setpw-" + suffix, email, true, null);
        MvcResult result = google(false).andExpect(status().isOk()).andReturn();
        String username = JsonPath.read(result.getResponse().getContentAsString(), "$.username");
        String access = token(result);

        login(username, "").andExpect(status().isBadRequest());
        login(username, "anything").andExpect(status().isUnauthorized());

        // ตั้งรหัสผ่านผ่านขั้นตอนเปลี่ยนรหัสผ่านเดิม (รหัสยืนยันทางอีเมล — ไม่ต้องใช้รหัสเดิม)
        mvc.perform(post("/api/users/me/password/code").header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk());
        String code = capturedCode(email);
        String resetToken = JsonPath.read(mvc.perform(post("/api/users/me/password/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/users/me/password").header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .cookie(refreshCookie(result)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resetToken\":\"" + resetToken + "\",\"newPassword\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());

        login(username, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void existingAccountWithSameVerifiedEmail_isLinked_oldPasswordIsCleared_oldSessionsLoggedOut_andResponseSaysLinked() throws Exception {
        User existing = passwordUser("Linked." + suffix + "@Example.com");
        Cookie oldSession = refreshCookie(login(existing.getUsername(), PASSWORD).andExpect(status().isOk()).andReturn());
        googleSays("sub-link-" + suffix, "linked." + suffix + "@example.com", true, "Someone Else");

        MvcResult result = google(false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(existing.getUsername()))
                .andExpect(jsonPath("$.googleLinked").value(true))
                .andReturn();

        User linked = userRepository.findById(existing.getId()).orElseThrow();
        assertThat(linked.getGoogleSub()).isEqualTo("sub-link-" + suffix);
        assertThat(linked.getPassword()).isNull(); // คนที่สมัครด้วยอีเมลนี้ไว้ก่อน (ถ้ามี) ใช้รหัสเดิมไม่ได้อีก
        assertThat(linked.getFullName()).isEqualTo("Existing User"); // ไม่เขียนทับข้อมูลเดิม
        assertThat(userRepository.findByEmailIgnoreCase(linked.getEmail())).hasSize(1); // ไม่สร้างบัญชีซ้ำ
        mvc.perform(post("/api/auth/refresh").cookie(oldSession)).andExpect(status().isUnauthorized());
        login(existing.getUsername(), PASSWORD).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token(result)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasPassword").value(false));

        // ครั้งต่อไปเจอจาก google_sub -> ไม่ล้างอะไรอีก และไม่แจ้งว่าเพิ่งผูก
        google(false).andExpect(status().isOk()).andExpect(jsonPath("$.googleLinked").doesNotExist());
    }

    @Test
    void linkedAccount_canSetANewPasswordThroughTheEmailVerifiedFlow_andThenLoginWithIt() throws Exception {
        User existing = passwordUser("relink." + suffix + "@example.com");
        googleSays("sub-relink-" + suffix, existing.getEmail(), true, null);
        MvcResult result = google(false).andExpect(status().isOk()).andReturn();
        String access = token(result);

        mvc.perform(post("/api/users/me/password/code").header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk());
        String code = capturedCode(existing.getEmail());
        String resetToken = JsonPath.read(mvc.perform(post("/api/users/me/password/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/users/me/password").header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .cookie(refreshCookie(result)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resetToken\":\"" + resetToken + "\",\"newPassword\":\"NewPassw0rd!x\"}"))
                .andExpect(status().isOk());

        login(existing.getUsername(), "NewPassw0rd!x").andExpect(status().isOk());
        login(existing.getUsername(), PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void returningGoogleUser_isFoundBySub_evenAfterChangingEmail() throws Exception {
        googleSays("sub-back-" + suffix, "g.back." + suffix + "@gmail.com", true, null);
        String username = JsonPath.read(google(false).andReturn().getResponse().getContentAsString(), "$.username");

        googleSays("sub-back-" + suffix, "renamed." + suffix + "@gmail.com", true, null);
        google(false).andExpect(status().isOk()).andExpect(jsonPath("$.username").value(username));
        assertThat(userRepository.findByEmailIgnoreCase("renamed." + suffix + "@gmail.com")).isEmpty();
    }

    @Test
    void unverifiedGoogleEmail_isNeverLinkedNorCreated() throws Exception {
        User existing = passwordUser("unverified." + suffix + "@example.com");
        googleSays("sub-unverified-" + suffix, existing.getEmail(), false, null);

        google(false)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("GOOGLE_EMAIL_NOT_VERIFIED"));
        assertThat(userRepository.findById(existing.getId()).orElseThrow().getGoogleSub()).isNull();

        String fresh = "unverified.new." + suffix + "@example.com";
        createdEmails.add(fresh);
        googleSays("sub-unverified2-" + suffix, fresh, false, null);
        google(false).andExpect(status().isForbidden());
        assertThat(userRepository.findByEmailIgnoreCase(fresh)).isEmpty();
    }

    @Test
    void emailAlreadyLinkedToAnotherGoogleAccount_isConflict() throws Exception {
        User existing = passwordUser("taken." + suffix + "@example.com");
        existing.setGoogleSub("sub-original-" + suffix);
        userRepository.save(existing);
        googleSays("sub-intruder-" + suffix, existing.getEmail(), true, null);

        google(false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GOOGLE_ACCOUNT_CONFLICT"));
        assertThat(userRepository.findById(existing.getId()).orElseThrow().getGoogleSub()).isEqualTo("sub-original-" + suffix);
    }

    @Test
    void usernameFromEmailAlreadyTaken_getsANumberSuffix() throws Exception {
        User existing = passwordUser("someone." + suffix + "@example.com");
        String takenBase = "dup" + suffix;
        existing.setUsername(takenBase);
        userRepository.save(existing);
        googleSays("sub-dup-" + suffix, "dup" + suffix + "@gmail.com", true, null);

        String username = JsonPath.read(google(false).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.username");

        assertThat(username).startsWith(takenBase).isNotEqualTo(takenBase).matches("^[A-Za-z0-9]{3,50}$");
    }

    @Test
    void withoutXRequestedWithHeader_isRejectedBeforeTalkingToGoogle() throws Exception {
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"abc\"}"))
                .andExpect(status().isForbidden());
        verify(googleVerifier, never()).verifyAuthorizationCode(any());
    }

    @Test
    void invalidCode_returns401WithThaiMessage_andNoCookie() throws Exception {
        when(googleVerifier.verifyAuthorizationCode(any())).thenThrow(new AccountException(HttpStatus.UNAUTHORIZED,
                "GOOGLE_AUTH_FAILED", "เข้าสู่ระบบด้วย Google ไม่สำเร็จ กรุณาลองใหม่อีกครั้ง"));

        google(false)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GOOGLE_AUTH_FAILED"))
                .andExpect(jsonPath("$.message").value("เข้าสู่ระบบด้วย Google ไม่สำเร็จ กรุณาลองใหม่อีกครั้ง"))
                .andExpect(result -> assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull());
    }

    @Test
    void blankCode_returns400() throws Exception {
        mvc.perform(post("/api/auth/google").header("X-Requested-With", "XMLHttpRequest")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    // ===================== ช่วย =====================

    private void googleSays(String sub, String email, boolean verified, String name) {
        createdEmails.add(email);
        when(googleVerifier.verifyAuthorizationCode("google-code")).thenReturn(new GoogleIdentity(sub, email, verified, name));
    }

    private User passwordUser(String email) {
        User user = new User();
        user.setUsername("gtest" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setFullName("Existing User");
        createdEmails.add(email);
        return userRepository.save(user);
    }

    private ResultActions google(boolean rememberMe) throws Exception {
        return mvc.perform(post("/api/auth/google").header("X-Requested-With", "XMLHttpRequest")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"google-code\",\"rememberMe\":" + rememberMe + "}"));
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
    }

    private static String token(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.token");
    }

    private static Cookie refreshCookie(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(RefreshTokenCookieFactory.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        return new Cookie(cookie.getName(), cookie.getValue());
    }

    /** อีเมลถูกส่งแบบ async -> รอให้ executor เรียก EmailService แล้วดึงรหัสล่าสุด */
    private String capturedCode(String to) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(emailService, timeout(3000).atLeastOnce()).sendVerificationCode(eq(to), code.capture(), anyLong(), eq(Purpose.PASSWORD_CHANGE));
        return code.getValue();
    }
}
