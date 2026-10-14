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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.Arrays;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * หน้าโปรไฟล์ผ่าน HTTP + DB จริง — mock แค่ AvatarStorage (ห้ามอัปโหลดขึ้น Cloudinary จริง) และ EmailService (ดักรหัส 6 หลัก)
 * user ชั่วคราวชื่อสุ่มต่อเทสต์ ลบทิ้งตอนจบ (verification_code / refresh_token ลบตามด้วย ON DELETE CASCADE)
 */
@SpringBootTest
class ProfileControllerTest {

    private static final String PASSWORD = "OldPassw0rd!";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @MockitoBean private AvatarStorage avatarStorage;
    @MockitoBean private EmailService emailService;

    private MockMvc mvc;
    private final List<Long> createdUsers = new ArrayList<>();
    private User user;
    private Session session;

    record Session(String accessToken, Cookie refresh) {}

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        user = newUser("prof");
        session = login(user.getUsername(), PASSWORD);
    }

    @AfterEach
    void tearDown() {
        createdUsers.forEach(userRepository::deleteById);
    }

    // ===================== โปรไฟล์ / username =====================

    @Test
    void profile_requiresLogin_andShowsEmailButNeverThePassword() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(user.getUsername()))
                .andExpect(jsonPath("$.email").value(user.getEmail()))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void changeUsername_keepsTheUserLoggedIn_withTheSameToken() throws Exception {
        String newName = "renamed" + suffix();
        mvc.perform(patch("/api/users/me/username").header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"" + newName + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(newName));

        // token เดิม (ผูกกับ user id) ยังใช้ได้ และเห็นชื่อใหม่
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(newName));
        // refresh ก็ได้ชื่อใหม่
        mvc.perform(post("/api/auth/refresh").cookie(session.refresh()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(newName));
    }

    @Test
    void changeUsername_takenOrInvalid_isRejected() throws Exception {
        User other = newUser("taken");
        mvc.perform(patch("/api/users/me/username").header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"" + other.getUsername() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"))
                .andExpect(jsonPath("$.message").value("ชื่อผู้ใช้นี้ถูกใช้แล้ว"));
        mvc.perform(patch("/api/users/me/username").header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"bad name!\"}"))
                .andExpect(status().isBadRequest());
    }

    // ===================== รูปโปรไฟล์ (Cloudinary mock) =====================

    @Test
    void avatar_upload_storesUrlAndPublicId_andDeletesThePreviousImage() throws Exception {
        when(avatarStorage.isConfigured()).thenReturn(true);
        when(avatarStorage.upload(any())).thenReturn(
                new AvatarStorage.StoredImage("https://res.cloudinary.example.invalid/a1.png", "auoyoo/avatars/a1"),
                new AvatarStorage.StoredImage("https://res.cloudinary.example.invalid/a2.png", "auoyoo/avatars/a2"));

        uploadAvatar(PNG, "me.png").andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value("https://res.cloudinary.example.invalid/a1.png"));
        verify(avatarStorage, never()).delete(any());

        uploadAvatar(PNG, "me2.png").andExpect(status().isOk());
        verify(avatarStorage).delete("auoyoo/avatars/a1");
        User saved = userRepository.findById(user.getId()).orElseThrow();
        assertThat(saved.getAvatarUrl()).isEqualTo("https://res.cloudinary.example.invalid/a2.png");
        assertThat(saved.getAvatarPublicId()).isEqualTo("auoyoo/avatars/a2");
    }

    @Test
    void avatar_typeIsCheckedFromTheBytes_notTheName_andSizeIsLimited() throws Exception {
        when(avatarStorage.isConfigured()).thenReturn(true);
        uploadAvatar("not really an image".getBytes(), "fake.jpg")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("รองรับเฉพาะไฟล์รูป JPG, PNG, WebP ขนาดไม่เกิน 5 MB"));

        byte[] big = Arrays.copyOf(PNG, 5 * 1024 * 1024 + 1);
        uploadAvatar(big, "big.png").andExpect(status().isBadRequest());
        verify(avatarStorage, never()).upload(any());
    }

    @Test
    void avatar_withoutCloudinaryConfigured_returns503() throws Exception {
        when(avatarStorage.isConfigured()).thenReturn(false);
        uploadAvatar(PNG, "me.png").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("STORAGE_NOT_CONFIGURED"));
    }

    // ===================== เปลี่ยนอีเมล =====================

    @Test
    void emailChange_fullFlow_codeGoesToNewEmail_andOldEmailIsNotified() throws Exception {
        String token = confirmPassword(PASSWORD).andExpect(status().isOk()).andReturnToken();
        String newEmail = "new" + suffix() + "@example.com";

        requestEmailCode(token, newEmail).andExpect(status().isOk()).andExpect(jsonPath("$.sentTo").value(newEmail));
        String code = capturedCode(newEmail, Purpose.EMAIL_CHANGE);

        authed(post("/api/users/me/email/confirm"), "{\"token\":\"" + token + "\",\"code\":\"" + wrong(code) + "\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CODE"));
        authed(post("/api/users/me/email/confirm"), "{\"token\":\"" + token + "\",\"code\":\"" + code + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(newEmail));

        assertThat(userRepository.findById(user.getId()).orElseThrow().getEmail()).isEqualTo(newEmail);
        verify(emailService, timeout(3000)).sendEmailChangedNotice(user.getEmail(), newEmail);
    }

    @Test
    void emailChange_wrongPassword_isCounted_thenLimited() throws Exception {
        confirmPassword("WrongPass1!").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WRONG_PASSWORD"))
                .andExpect(jsonPath("$.message").value("รหัสผ่านไม่ถูกต้อง"))
                .andExpect(jsonPath("$.attemptsLeft").value(4));
        for (int i = 0; i < 4; i++) confirmPassword("WrongPass1!");
        confirmPassword(PASSWORD).andExpect(status().isTooManyRequests());
    }

    @Test
    void emailChange_sameOrTakenEmail_isRejected_andNeedsTheStepToken() throws Exception {
        String token = confirmPassword(PASSWORD).andReturnToken();
        User other = newUser("owner");

        requestEmailCode(token, user.getEmail().toUpperCase()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SAME_EMAIL"))
                .andExpect(jsonPath("$.message").value("อีเมลนี้เป็นอีเมลปัจจุบันของคุณ"));
        requestEmailCode(token, other.getEmail()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.message").value("อีเมลนี้ถูกใช้แล้ว"));
        requestEmailCode(session.accessToken(), "x" + suffix() + "@example.com") // access token ใช้แทน step token ไม่ได้
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ACTION_TOKEN"));
    }

    @Test
    void emailChange_emailTakenWhileWaitingForTheCode_isCheckedAgainOnConfirm() throws Exception {
        String token = confirmPassword(PASSWORD).andReturnToken();
        String newEmail = "race" + suffix() + "@example.com";
        requestEmailCode(token, newEmail).andExpect(status().isOk());
        String code = capturedCode(newEmail, Purpose.EMAIL_CHANGE);

        User sneaky = newUser("sneak");          // มีคนสมัครด้วยอีเมลนั้นระหว่างรอ
        sneaky.setEmail(newEmail);
        userRepository.save(sneaky);

        authed(post("/api/users/me/email/confirm"), "{\"token\":\"" + token + "\",\"code\":\"" + code + "\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
    }

    // ===================== เปลี่ยนรหัสผ่าน =====================

    @Test
    void passwordChange_keepsThisDevice_andLogsOutEveryOtherDeviceImmediately() throws Exception {
        Session otherDevice = login(user.getUsername(), PASSWORD);

        authed(post("/api/users/me/password/code"), "").andExpect(status().isOk()).andExpect(jsonPath("$.sentTo").value(user.getEmail()));
        String code = capturedCode(user.getEmail(), Purpose.PASSWORD_CHANGE);
        String resetToken = JsonPath.read(authed(post("/api/users/me/password/verify"), "{\"code\":\"" + code + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.token");

        authed(post("/api/users/me/password"), "{\"resetToken\":\"" + resetToken + "\",\"newPassword\":\"" + PASSWORD + "\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SAME_PASSWORD"));

        Thread.sleep(1100); // JWT นับเวลาเป็นวินาที: ให้ token เดิมออกก่อนเวลาเปลี่ยนรหัสอย่างน้อย 1 วินาที
        String newAccess = JsonPath.read(mvc.perform(post("/api/users/me/password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(session)).cookie(session.refresh())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resetToken\":\"" + resetToken + "\",\"newPassword\":\"NewPassw0rd!\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.token");

        // เครื่องนี้: token ใหม่ใช้ได้ refresh cookie เดิมยังใช้ได้
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + newAccess)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").cookie(session.refresh())).andExpect(status().isOk());
        // เครื่องอื่น: access token เดิมใช้ไม่ได้ทันที และ refresh ไม่ได้
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(otherDevice))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(otherDevice.refresh())).andExpect(status().isUnauthorized());
        // login ด้วยรหัสใหม่ได้
        login(user.getUsername(), "NewPassw0rd!");
    }

    @Test
    void codesCannotBeUsedAcrossFlows() throws Exception {
        // รหัสจาก "ลืมรหัสผ่าน" เอามาใช้เปลี่ยนรหัสผ่านไม่ได้
        mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + user.getEmail() + "\"}")).andExpect(status().isOk());
        String resetCode = capturedCode(user.getEmail(), Purpose.PASSWORD_RESET);
        authed(post("/api/users/me/password/verify"), "{\"code\":\"" + resetCode + "\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CODE"));

        // token จากงานเปลี่ยนรหัสผ่านเอาไปใช้กับ endpoint ลืมรหัสผ่านไม่ได้
        authed(post("/api/users/me/password/code"), "").andExpect(status().isOk());
        String changeCode = capturedCode(user.getEmail(), Purpose.PASSWORD_CHANGE);
        String changeToken = JsonPath.read(authed(post("/api/users/me/password/verify"), "{\"code\":\"" + changeCode + "\"}")
                .andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resetToken\":\"" + changeToken + "\",\"newPassword\":\"NewPassw0rd!\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"));
    }

    @Test
    void expiredOrWrongCode_onPasswordChange() throws Exception {
        authed(post("/api/users/me/password/code"), "").andExpect(status().isOk());
        String code = capturedCode(user.getEmail(), Purpose.PASSWORD_CHANGE);
        authed(post("/api/users/me/password/verify"), "{\"code\":\"" + wrong(code) + "\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.attemptsLeft").value(4));

        org.springframework.jdbc.core.JdbcTemplate jdbc = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        jdbc.update("UPDATE verification_code SET expires_at = NOW() - INTERVAL '1 minute' WHERE user_id = ?", user.getId());
        authed(post("/api/users/me/password/verify"), "{\"code\":\"" + code + "\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CODE_EXPIRED"));
    }

    // ===================== ช่วย =====================

    private User newUser(String prefix) {
        String s = suffix();
        User u = new User();
        u.setUsername(prefix + s);
        u.setEmail(prefix + s + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORD));
        u = userRepository.save(u);
        createdUsers.add(u.getId());
        return u;
    }

    private static String suffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private Session login(String username, String password) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\",\"rememberMe\":true}"))
                .andExpect(status().isOk()).andReturn();
        Cookie c = r.getResponse().getCookie(RefreshTokenCookieFactory.COOKIE_NAME);
        return new Session(JsonPath.read(r.getResponse().getContentAsString(), "$.token"), new Cookie(c.getName(), c.getValue()));
    }

    private static String bearer(Session s) {
        return "Bearer " + s.accessToken();
    }

    private ResultActions authed(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String json) throws Exception {
        return mvc.perform(req.header(HttpHeaders.AUTHORIZATION, bearer(session)).contentType(MediaType.APPLICATION_JSON)
                .content(json.isEmpty() ? "{}" : json));
    }

    private TokenResult confirmPassword(String password) throws Exception {
        return new TokenResult(authed(post("/api/users/me/password-confirm"), "{\"password\":\"" + password + "\"}"));
    }

    private ResultActions requestEmailCode(String token, String email) throws Exception {
        return authed(post("/api/users/me/email/code"), "{\"token\":\"" + token + "\",\"newEmail\":\"" + email + "\"}");
    }

    private ResultActions uploadAvatar(byte[] bytes, String name) throws Exception {
        return mvc.perform(multipart("/api/users/me/avatar").file(new MockMultipartFile("file", name, "image/png", bytes))
                .header(HttpHeaders.AUTHORIZATION, bearer(session)));
    }

    /** อีเมลถูกส่งแบบ async -> รอให้ executor เรียก EmailService แล้วดึงรหัสล่าสุด */
    private String capturedCode(String to, Purpose purpose) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(emailService, timeout(3000).atLeastOnce()).sendVerificationCode(eq(to), code.capture(), anyLong(), eq(purpose));
        return code.getValue();
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    /** ResultActions + ดึง token จาก body */
    record TokenResult(ResultActions actions) {
        TokenResult andExpect(org.springframework.test.web.servlet.ResultMatcher m) throws Exception {
            actions.andExpect(m);
            return this;
        }
        String andReturnToken() throws Exception {
            return JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.token");
        }
    }
}
