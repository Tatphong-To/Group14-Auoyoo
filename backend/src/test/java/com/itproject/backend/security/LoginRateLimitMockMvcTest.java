package com.itproject.backend.security;

import com.itproject.backend.controller.AuthController;
import com.itproject.backend.dto.AuthResponse;
import com.itproject.backend.dto.LoginRequest;
import com.itproject.backend.exception.GlobalExceptionHandler;
import com.itproject.backend.service.AuthService;
import com.itproject.backend.service.RefreshTokenService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/auth/login กับ LoginRateLimiter ผ่าน MockMvc แบบ standalone (ไม่มี Spring context / DB) + GlobalExceptionHandler จริง
 * AuthService เป็น mock: รหัสผิด/ไม่มี username = BadCredentialsException (สิ่งที่ DaoAuthenticationProvider โยนจริง)
 * ถ้า authService.login ไม่ถูกเรียก = ไม่ถึง AuthenticationManager/BCrypt
 * Clock ปลอม + IP ต่อคำขอกำหนดเองทุกครั้ง (limiter สร้างใหม่ทุกเทสต์ จึงไม่รบกวนกันและไม่แชร์กับ Spring context อื่น)
 */
class LoginRateLimitMockMvcTest {

    private static final class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration d) { now = now.plus(d); }

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private static final String IP = "203.0.113.10";
    private static final String GOOD = "Passw0rd!x";

    private final MutableClock clock = new MutableClock();
    private AuthService authService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        // รหัส GOOD = สำเร็จ, อย่างอื่น = รหัสผิด/ไม่มี username (ข้อยกเว้นเดียวกัน)
        when(authService.login(any(LoginRequest.class))).thenAnswer(inv -> {
            LoginRequest r = inv.getArgument(0);
            if (!GOOD.equals(r.getPassword())) {
                throw new BadCredentialsException("Bad credentials");
            }
            return new AuthService.AuthSession(new AuthResponse("access-token", r.getUsername(), null), "refresh-token", false);
        });
        LoginRateLimiter limiter = new LoginRateLimiter(clock, true, 5, Duration.ofMinutes(15), 30, Duration.ofMinutes(15), false);
        AuthController controller = new AuthController(authService, mock(RefreshTokenService.class),
                new RefreshTokenCookieFactory(true, "Lax"), limiter, mock(GoogleSignInVerifier.class));
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private ResultActions login(String username, String password, String ip) throws Exception {
        return login(username, password, ip, null);
    }

    private ResultActions login(String username, String password, String ip, String forwardedFor) throws Exception {
        var req = post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}")
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                });
        if (forwardedFor != null) {
            req.header("X-Forwarded-For", forwardedFor);
        }
        return mvc.perform(req);
    }

    private void failTimes(String username, String ip, int n) throws Exception {
        for (int i = 0; i < n; i++) {
            login(username, "wrong-" + i, ip).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void sixthAttemptAfterFiveFailures_gets429WithRetryAfter_andNeverReachesAuthentication() throws Exception {
        failTimes("alice", IP, 5);

        MvcResult blocked = login("alice", GOOD, IP) // รหัสถูกก็ไม่ได้ตรวจ — ถูกจำกัดก่อน
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andReturn();

        assertThat(Long.parseLong(blocked.getResponse().getHeader(HttpHeaders.RETRY_AFTER))).isEqualTo(900);
        verify(authService, times(5)).login(any(LoginRequest.class)); // ครั้งที่ 6 ไม่ถึง authService/BCrypt
        assertThat(blocked.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("alice");
    }

    @Test
    void successBeforeTheLimit_resetsTheUsernameIpCounter() throws Exception {
        failTimes("alice", IP, 4);
        login("alice", GOOD, IP).andExpect(status().isOk());

        failTimes("alice", IP, 5); // นับใหม่ — 5 ครั้งนี้ยังได้ 401 ทั้งหมด
        login("alice", "wrong", IP).andExpect(status().isTooManyRequests());
    }

    @Test
    void afterFifteenMinutes_loginCanBeTriedAgain() throws Exception {
        failTimes("alice", IP, 5);
        login("alice", GOOD, IP).andExpect(status().isTooManyRequests());

        clock.advance(Duration.ofMinutes(15));

        login("alice", GOOD, IP).andExpect(status().isOk());
    }

    @Test
    void sameAccountFromAnotherIp_isNotBlocked() throws Exception {
        failTimes("alice", IP, 5);
        login("alice", GOOD, IP).andExpect(status().isTooManyRequests());

        login("alice", GOOD, "198.51.100.7").andExpect(status().isOk());
    }

    @Test
    void thirtyFailuresAcrossAccountsFromOneIp_blockThatIp() throws Exception {
        for (int i = 0; i < 30; i++) {
            login("user" + i, "wrong", IP).andExpect(status().isUnauthorized());
        }
        login("someone-new", GOOD, IP).andExpect(status().isTooManyRequests()).andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        verify(authService, never()).login(argThat(r -> "someone-new".equals(r.getUsername())));
    }

    @Test
    void spoofedForwardedFor_doesNotChangeTheCountedIp() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("alice", "wrong", IP, "10.0.0." + i).andExpect(status().isUnauthorized());
        }
        login("alice", GOOD, IP, "10.9.9.9").andExpect(status().isTooManyRequests());
    }

    @Test
    void successfulLogins_doNotCountTowardsTheIpLimit() throws Exception {
        for (int i = 0; i < 35; i++) {
            login("member" + i, GOOD, IP).andExpect(status().isOk());
        }
        login("member-x", "wrong", IP).andExpect(status().isUnauthorized()); // ยังไม่ถึง 429
    }

    @Test
    void unknownUserAndWrongPassword_getIdenticalResponses_beforeAndAfterTheLimit() throws Exception {
        String unknown401 = login("no-such-user", "wrong", IP).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String wrong401 = login("alice", "wrong", "198.51.100.7").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(unknown401).isEqualTo(wrong401);

        failTimes("no-such-user", IP, 4);
        failTimes("alice", "198.51.100.7", 4);
        MvcResult unknown429 = login("no-such-user", "wrong", IP).andExpect(status().isTooManyRequests()).andReturn();
        MvcResult known429 = login("alice", "wrong", "198.51.100.7").andExpect(status().isTooManyRequests()).andReturn();

        assertThat((String) JsonPath.read(unknown429.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.message"))
                .isEqualTo(JsonPath.read(known429.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.message"));
        assertThat(unknown429.getResponse().getHeader(HttpHeaders.RETRY_AFTER))
                .isEqualTo(known429.getResponse().getHeader(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void validationErrors_areNotCountedAsFailures() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"alice\",\"password\":\"\"}")
                            .with(r -> {
                                r.setRemoteAddr(IP);
                                return r;
                            }))
                    .andExpect(status().isBadRequest());
        }
        login("alice", GOOD, IP).andExpect(status().isOk());
        verify(authService, times(1)).login(any(LoginRequest.class));
    }

    @Test
    void otherErrors_areNotCountedAsFailures() throws Exception {
        doThrow(new IllegalStateException("db down")).when(authService).login(any(LoginRequest.class));
        for (int i = 0; i < 6; i++) {
            try {
                login("alice", GOOD, IP);
            } catch (Exception e) {
                // standalone MockMvc ส่ง exception ที่ไม่มี handler ออกมาตรง ๆ — ไม่ใช่สิ่งที่ทดสอบ
            }
        }
        verify(authService, times(6)).login(any(LoginRequest.class)); // ไม่โดน 429 เพราะไม่นับ
    }
}
