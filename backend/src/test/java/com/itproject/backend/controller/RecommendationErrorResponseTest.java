package com.itproject.backend.controller;

import com.itproject.backend.exception.GlobalExceptionHandler;
import com.itproject.backend.exception.LlmUnavailableException;
import com.itproject.backend.exception.RecommendationExceptionHandler;
import com.itproject.backend.service.RecommendationService;
import com.itproject.backend.llm.CompareAnalysisService;
import com.itproject.backend.service.UserActivityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.client.RestClientException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** status/ข้อความที่ผู้ใช้เห็นเมื่อระบบข้างหลังล่ม — ใช้ exception handler จริงทั้งสองตัว ไม่ต้องมี DB */
class RecommendationErrorResponseTest {

    private RecommendationService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(RecommendationService.class);
        mvc = MockMvcBuilders.standaloneSetup(new RecommendationController(service, mock(UserActivityService.class),
                        mock(CompareAnalysisService.class), 300, 5))
                .setControllerAdvice(new RecommendationExceptionHandler(), new GlobalExceptionHandler())
                .build();
    }

    // เดิมหลุดไป catch-all: 500 "Something went wrong. Please try again later."
    @Test
    void databaseDown_returns503WithThaiMessage() throws Exception {
        when(service.query(anyString(), any())).thenThrow(new DataAccessResourceFailureException("Unable to acquire JDBC Connection"));

        mvc.perform(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"เมาส์\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("ระบบฐานข้อมูลไม่พร้อมใช้งาน กรุณาลองใหม่ภายหลัง"));
    }

    // เคยได้ 400 "รูปแบบข้อมูลไม่ถูกต้อง กรุณาส่งข้อความในรูปแบบ JSON..." — Spring จับคู่ handler จาก cause
    // (HttpMessageNotReadableException) แล้ว RecommendationExceptionHandler มาก่อน GlobalExceptionHandler
    @Test
    void ollamaMalformedJson_returns503NotBlamingUser() throws Exception {
        HttpMessageNotReadableException parseError = new HttpMessageNotReadableException(
                "JSON parse error: Unexpected end-of-input", new MockHttpInputMessage(new byte[0]));
        when(service.query(anyString(), any())).thenThrow(new LlmUnavailableException("Ollama request failed",
                new RestClientException("Error while extracting response", parseError)));

        mvc.perform(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"เมาส์\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("บริการ AI ไม่พร้อมใช้งาน"));
    }

    @Test
    void userBodyNotJson_stillReturns400() throws Exception {
        mvc.perform(post("/api/recommend/query").contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("รูปแบบข้อมูลไม่ถูกต้อง")));
    }

    @Test
    void cannotOpenTransaction_returns503WithThaiMessage() throws Exception {
        when(service.auto()).thenThrow(new CannotCreateTransactionException("Could not open JPA EntityManager"));

        mvc.perform(get("/api/recommend/auto"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("ระบบฐานข้อมูลไม่พร้อมใช้งาน กรุณาลองใหม่ภายหลัง"));
    }
}
