package com.itproject.backend.controller;

import com.jayway.jsonpath.JsonPath;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.repository.VerificationCodeRepository;
import com.itproject.backend.security.RefreshTokenCookieFactory;
import com.itproject.backend.service.EmailService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TC-AUTH-008: รีเซ็ตรหัสผ่านแล้ว refresh token ของทุก session เดิมใช้ไม่ได้ (PasswordResetService.resetPassword -> revokeAllForUser)
 * TC-AUTH-010: กรอกรหัสผิดครบ 5 ครั้งผ่าน API -> CODE_LOCKED และนับครั้งไว้ในแถวรหัส (VerificationCodeService.MAX_ATTEMPTS)
 * mock แค่ EmailService เพื่อดักรหัส 6 หลัก (ไม่ส่งอีเมลจริง) — user ชื่อ/อีเมลสุ่มต่อเทสต์ จึงไม่ชน cooldown ของ
 * VerificationCodeRateLimiter (นับแยกตามอีเมล) กับเทสต์อื่น; ลบ user ตอนจบ (รหัส/refresh token ลบตาม ON DELETE CASCADE)
 */
@SpringBootTest
class PasswordResetSessionAndLockTest {

    private static final String OLD_PASSWORD = "OldPassw0rd!";
    private static final String NEW_PASSWORD = "NewPassw0rd!";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private VerificationCodeRepository verificationCodeRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private PlatformTransactionManager transactionManager;
    @MockitoBean private EmailService emailService;

    private MockMvc mvc;
    private User user;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        user = new User();
        user.setUsername("resetp1" + suffix);
        user.setEmail("resetp1" + suffix + "@example.com");
        user.setPassword(passwordEncoder.encode(OLD_PASSWORD));
        user = userRepository.save(user);
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteById(user.getId());
    }

    // TC-AUTH-008
    @Test
    void resetPassword_revokesRefreshTokensOfEveryExistingSession_andWorksOnlyOnce() throws Exception {
        Cookie sessionA = refreshCookieFrom(login(user.getUsername(), OLD_PASSWORD).andExpect(status().isOk()).andReturn());
        Cookie sessionB = refreshCookieFrom(login(user.getUsername(), OLD_PASSWORD).andExpect(status().isOk()).andReturn());
        assertThat(sessionA.getValue()).isNotEqualTo(sessionB.getValue());
        refresh(sessionA).andExpect(status().isOk());
        refresh(sessionB).andExpect(status().isOk());

        String code = requestCodeAndCapture();
        String resetToken = JsonPath.read(verify(code).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.resetToken");

        reset(resetToken, NEW_PASSWORD).andExpect(status().isOk());

        // ทั้งสอง session เดิมหลุด — ต้อง login ใหม่
        refresh(sessionA).andExpect(status().isUnauthorized());
        refresh(sessionB).andExpect(status().isUnauthorized());
        // รีเซ็ตได้ครั้งเดียว
        reset(resetToken, "AnotherPassw0rd!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"));
        login(user.getUsername(), NEW_PASSWORD).andExpect(status().isOk());
    }

    // TC-AUTH-010
    @Test
    void fiveWrongCodes_lockTheCode_andAttemptsAreRecorded() throws Exception {
        String code = requestCodeAndCapture();
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int expectedLeft = 4; expectedLeft >= 1; expectedLeft--) {
            verify(wrong)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_CODE"))
                    .andExpect(jsonPath("$.attemptsLeft").value(expectedLeft));
        }
        verify(wrong)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CODE_LOCKED"));

        // ล็อกแล้ว รหัสที่ถูกก็ใช้ไม่ได้ ต้องขอรหัสใหม่
        verify(code)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CODE_LOCKED"));

        // finder นี้มี @Lock(PESSIMISTIC_WRITE) = SELECT ... FOR UPDATE จึงต้องอยู่ใน transaction (ไม่ใช่ read-only)
        // เปิด transaction เฉพาะตอนอ่านแถว หลัง HTTP request ทั้งหมดจบแล้ว — ไม่ครอบ request ฝั่ง server; commit แล้วปล่อยล็อกทันที
        VerificationCode saved = new TransactionTemplate(transactionManager).execute(tx -> verificationCodeRepository
                .findFirstByUser_IdAndPurposeOrderByCreatedAtDescIdDesc(user.getId(), VerificationCode.Purpose.PASSWORD_RESET)
                .orElseThrow());
        assertThat(saved).isNotNull();
        assertThat(saved.getAttempts()).isEqualTo(5);
        assertThat(saved.isUsed()).isTrue();
    }

    private String requestCodeAndCapture() throws Exception {
        mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + user.getEmail() + "\"}"))
                .andExpect(status().isOk());
        // ส่งอีเมลแบบ async -> รอให้ executor เรียก EmailService ก่อนค่อยดึงรหัส
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(emailService, timeout(3000)).sendVerificationCode(
                eq(user.getEmail()), code.capture(), anyLong(), eq(VerificationCode.Purpose.PASSWORD_RESET));
        return code.getValue();
    }

    private ResultActions verify(String code) throws Exception {
        return mvc.perform(post("/api/auth/verify-reset-code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + user.getEmail() + "\",\"code\":\"" + code + "\"}"));
    }

    private ResultActions reset(String resetToken, String newPassword) throws Exception {
        return mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"resetToken\":\"" + resetToken + "\",\"newPassword\":\"" + newPassword + "\"}"));
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\",\"rememberMe\":true}"));
    }

    private ResultActions refresh(Cookie refreshCookie) throws Exception {
        return mvc.perform(post("/api/auth/refresh").cookie(refreshCookie));
    }

    private Cookie refreshCookieFrom(MvcResult loginResult) {
        Cookie cookie = loginResult.getResponse().getCookie(RefreshTokenCookieFactory.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        return new Cookie(cookie.getName(), cookie.getValue());
    }
}
