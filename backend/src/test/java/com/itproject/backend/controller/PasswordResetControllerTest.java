package com.itproject.backend.controller;

import com.jayway.jsonpath.JsonPath;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.service.EmailService;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 3 ขั้นของลืมรหัสผ่านผ่าน HTTP + DB จริง (ต้องรัน migration 008 แล้ว) — mock แค่ EmailService เพื่อดักรหัส 6 หลัก
 * user ชั่วคราวชื่อสุ่มต่อเทสต์ ลบทิ้งตอนจบ (password_reset_code / refresh_token ลบตามด้วย ON DELETE CASCADE)
 */
@SpringBootTest
class PasswordResetControllerTest {

    private static final String OLD_PASSWORD = "OldPassw0rd!";
    private static final String NEW_PASSWORD = "NewPassw0rd!";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @MockitoBean private EmailService emailService;

    private MockMvc mvc;
    private User user;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        user = new User();
        user.setUsername("resettest" + suffix);
        user.setEmail("resettest" + suffix + "@example.com");
        user.setPassword(passwordEncoder.encode(OLD_PASSWORD));
        user = userRepository.save(user);
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteById(user.getId());
    }

    @Test
    void existingAndUnknownEmail_getTheExactSameResponse() throws Exception {
        String known = forgot(user.getEmail()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String unknown = forgot("nobody-" + UUID.randomUUID() + "@example.com")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(unknown).isEqualTo(known);
        assertThat(JsonPath.<Integer>read(known, "$.expiresInSeconds")).isEqualTo(300);
    }

    @Test
    void fullFlow_code_resetToken_newPassword_thenTokenCannotBeReused() throws Exception {
        String code = requestCodeAndCapture();

        // รหัสผิด -> บอกจำนวนครั้งที่เหลือ
        verify(user.getEmail(), code.equals("000000") ? "111111" : "000000")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CODE"))
                .andExpect(jsonPath("$.attemptsLeft").value(4));

        String resetToken = JsonPath.read(verify(user.getEmail(), code)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").value(600))
                .andReturn().getResponse().getContentAsString(), "$.resetToken");

        // รหัสเดิมใช้ซ้ำไม่ได้
        verify(user.getEmail(), code).andExpect(status().isBadRequest());

        // รหัสผ่านใหม่ซ้ำรหัสเดิม -> ปฏิเสธ แต่ token ยังใช้ต่อได้
        reset(resetToken, OLD_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SAME_PASSWORD"))
                .andExpect(jsonPath("$.message").value("รหัสผ่านใหม่ต้องไม่ซ้ำกับรหัสผ่านเดิม"));

        reset(resetToken, NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(user.getUsername()))
                .andExpect(jsonPath("$.message").value("เปลี่ยนรหัสผ่านสำเร็จ กรุณาเข้าสู่ระบบ"));

        // reset token ใช้ซ้ำไม่ได้
        reset(resetToken, "AnotherPassw0rd!")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"));

        // login ด้วยรหัสใหม่ได้ รหัสเดิมไม่ได้
        login(user.getUsername(), NEW_PASSWORD).andExpect(status().isOk());
        login(user.getUsername(), OLD_PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void weakNewPassword_isRejectedByTheSameRulesAsRegister() throws Exception {
        String code = requestCodeAndCapture();
        String resetToken = JsonPath.read(verify(user.getEmail(), code).andReturn().getResponse().getContentAsString(), "$.resetToken");

        reset(resetToken, "short").andExpect(status().isBadRequest());
        reset(resetToken, "nouppercase1!").andExpect(status().isBadRequest());
    }

    @Test
    void resendWithinCooldown_returns429WithRetryAfter_forUnknownEmailsToo() throws Exception {
        forgot(user.getEmail()).andExpect(status().isOk());
        forgot(user.getEmail()).andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));

        String unknown = "nobody-" + UUID.randomUUID() + "@example.com";
        forgot(unknown).andExpect(status().isOk());
        forgot(unknown).andExpect(status().isTooManyRequests());
    }

    @Test
    void forgotPassword_doesNotWaitForTheEmail_whichIsSentOnTheMailExecutor() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<String> senderThread = new AtomicReference<>();
        doAnswer(invocation -> {
            senderThread.set(Thread.currentThread().getName());
            release.await(5, TimeUnit.SECONDS); // จำลอง SMTP ช้า/ค้าง
            return null;
        }).when(emailService).sendVerificationCode(anyString(), anyString(), anyLong(), any());

        long started = System.nanoTime();
        forgot(user.getEmail()).andExpect(status().isOk());
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        try {
            // ตอบกลับทั้งที่อีเมลยังส่งไม่เสร็จ (SMTP ยังค้างอยู่อีก 5 วินาที)
            assertThat(elapsedMs).isLessThan(2000);
            org.mockito.Mockito.verify(emailService, timeout(2000)).sendVerificationCode(eq(user.getEmail()), anyString(), anyLong(), eq(VerificationCode.Purpose.PASSWORD_RESET));
            assertThat(senderThread.get()).startsWith("account-mail-");
        } finally {
            release.countDown();
        }
    }

    @Test
    void malformedCode_returns400() throws Exception {
        verify(user.getEmail(), "12ab").andExpect(status().isBadRequest());
    }

    private String requestCodeAndCapture() throws Exception {
        forgot(user.getEmail()).andExpect(status().isOk());
        // ส่งอีเมลแบบ async -> รอให้ executor เรียก EmailService ก่อนค่อยดึงรหัส
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(emailService, timeout(3000)).sendVerificationCode(eq(user.getEmail()), code.capture(), anyLong(), eq(VerificationCode.Purpose.PASSWORD_RESET));
        return code.getValue();
    }

    private ResultActions forgot(String email) throws Exception {
        return mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"));
    }

    private ResultActions verify(String email, String code) throws Exception {
        return mvc.perform(post("/api/auth/verify-reset-code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}"));
    }

    private ResultActions reset(String resetToken, String newPassword) throws Exception {
        return mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"resetToken\":\"" + resetToken + "\",\"newPassword\":\"" + newPassword + "\"}"));
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
    }
}
