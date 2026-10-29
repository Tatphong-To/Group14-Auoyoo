package com.itproject.backend.controller;

import com.itproject.backend.exception.LlmBusyException;
import com.itproject.backend.exception.LlmUnavailableException;
import com.itproject.backend.llm.LlmNarrationService;
import com.itproject.backend.llm.OllamaClient;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 429 ของ /api/recommend/* ผ่าน interceptor + GlobalExceptionHandler จริง — ตั้ง limit ต่ำเพื่อให้ชนเร็ว */
@SpringBootTest(properties = {
        "app.recommend.rate-limit.guest-per-window=2",
        "app.recommend.rate-limit.user-per-window=3"
})
class RecommendationRateLimitTest {

    @Autowired private WebApplicationContext context;
    @MockitoBean private OllamaClient ollamaClient;
    @MockitoBean private LlmNarrationService narrationService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("คำอธิบาย");
        when(narrationService.explainRecommendation(any())).thenReturn("คำอธิบาย");
    }

    @Test
    void guestOverLimit_gets429WithRetryAfter_whileLoggedInUserHasOwnQuota() throws Exception {
        // guest (IP เดียวกันของ MockMvc = 127.0.0.1) ได้ 2 ครั้ง
        mvc.perform(get("/api/recommend/auto")).andExpect(status().isOk());
        mvc.perform(get("/api/recommend/auto")).andExpect(status().isOk());
        mvc.perform(get("/api/recommend/auto"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("ใช้งาน AI แนะนำสินค้าบ่อยเกินไป")));

        // X-Forwarded-For ปลอมต้องหนี limit ไม่ได้ (ค่าเริ่มต้นไม่เชื่อ header นี้)
        mvc.perform(get("/api/recommend/auto").header("X-Forwarded-For", "9.9.9.9"))
                .andExpect(status().isTooManyRequests());

        // user ที่ login นับแยกตาม username ไม่โดน limit ของ IP
        mvc.perform(get("/api/recommend/auto").with(user("rate-limit-test-user")))
                .andExpect(status().isOk());
    }

    @Test
    void requestsEndingIn503AreNotCounted_successfulOnesStillHit429() throws Exception {
        // ใช้ IP แยกจากเทสต์อื่นในคลาสนี้ (limiter ตัวเดียวกันทั้ง context)
        RequestPostProcessor fromIp = request -> {
            request.setRemoteAddr("10.20.30.40");
            return request;
        };

        // Ollama ล่มไม่ทำให้ /auto ตอบ 503 แล้ว (ใช้ข้อความแม่แบบ) — จำลอง 503 จากชั้น narration ตรง ๆ
        when(narrationService.explainRecommendation(any()))
                .thenThrow(new LlmUnavailableException("down"))
                .thenThrow(new LlmBusyException("busy"))
                .thenThrow(new LlmUnavailableException("down"))
                .thenReturn("คำอธิบาย");

        // 3 ครั้งแรกล้มด้วย 503 (limit = 2) -> ต้องไม่กินโควตา จึงยังไม่เจอ 429
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/api/recommend/auto").with(fromIp)).andExpect(status().isServiceUnavailable());
        }
        // โควตาเต็ม 2 ครั้งยังอยู่ครบ แล้วครั้งที่ 3 ที่สำเร็จจึงโดน 429 ตามเดิม
        mvc.perform(get("/api/recommend/auto").with(fromIp)).andExpect(status().isOk());
        mvc.perform(get("/api/recommend/auto").with(fromIp)).andExpect(status().isOk());
        mvc.perform(get("/api/recommend/auto").with(fromIp)).andExpect(status().isTooManyRequests());
    }
}
