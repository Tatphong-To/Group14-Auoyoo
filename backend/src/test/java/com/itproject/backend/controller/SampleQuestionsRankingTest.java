package com.itproject.backend.controller;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.llm.OllamaClient;
import com.itproject.backend.llm.ProductFeature;
import com.itproject.backend.service.RecommendationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * คำถามตัวอย่าง 5 ข้อกับสินค้าจริงใน DB (อ่านอย่างเดียว) — mock OllamaClient ไม่เรียก Ollama จริง
 * ตรวจว่า 5 อันดับแรกตรงคุณสมบัติที่ขอจริงตามชื่อ/สเปก และ AI ได้รับข้อมูลว่าแต่ละชิ้นตรงข้อไหน (โค้ดคำนวณ)
 */
@SpringBootTest
class SampleQuestionsRankingTest {

    @Autowired private RecommendationService service;
    @MockitoBean private OllamaClient ollama;

    @BeforeEach
    void setUp() {
        when(ollama.generate(anyString(), anyString())).thenReturn("คำอธิบาย");
    }

    private static void allMatch(List<ProductResponse> products, ProductFeature f) {
        assertThat(products).hasSize(5).allSatisfy(p -> assertThat(f.match(p)).as(p.getProductName()).isPositive());
    }

    @Test
    void gamingHeadphoneUnder1500() {
        RecommendationResponse r = service.query("หูฟังเกมมิ่งงบ 1,500");
        assertThat(r.getCriteria().category()).isEqualTo("Headphone");
        allMatch(r.getProducts(), ProductFeature.GAMING);
        assertThat(r.getProducts()).allSatisfy(p -> assertThat(p.getPriceMax()).isLessThanOrEqualTo(new BigDecimal("1500")));
        assertThat(r.getMessage()).contains("\"เกมมิ่ง\" ตรง 5 จาก 5 ชิ้น");
    }

    @Test
    void notebookForLightWorkUnder20000() {
        RecommendationResponse r = service.query("โน้ตบุ๊กทำงานเบา ๆ งบ 20,000");
        assertThat(r.getCriteria().features()).containsExactly("OFFICE");
        allMatch(r.getProducts(), ProductFeature.OFFICE); // มี Office ในเครื่อง
        assertThat(r.getProducts()).allSatisfy(p -> assertThat(p.getPriceMax()).isLessThanOrEqualTo(new BigDecimal("20000")));
    }

    @Test
    void silentWirelessMouse_noWiredFill() {
        RecommendationResponse r = service.query("เมาส์ไร้สายเงียบ");
        allMatch(r.getProducts(), ProductFeature.WIRELESS);
        allMatch(r.getProducts(), ProductFeature.SILENT);
        assertThat(r.getMessage()).doesNotContain("ยังกรองตาม");
    }

    @Test
    void gamingKeyboard_notSurfaceKeyboards() {
        RecommendationResponse r = service.query("คีย์บอร์ดเกมมิ่ง");
        allMatch(r.getProducts(), ProductFeature.GAMING);
        assertThat(r.getProducts()).noneMatch(p -> p.getProductName().contains("Surface"));
    }

    @Test
    void noiseCancellingHeadphone_hasRealAnc() {
        RecommendationResponse r = service.query("หูฟังตัดเสียงรบกวน");
        allMatch(r.getProducts(), ProductFeature.NOISE_CANCELLING);
    }

    @Test
    void aiNarration_receivesCodeComputedMatches_andNoFallbackCallForKnownWords() {
        service.query("เมาส์ไร้สายเงียบ");
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(ollama, atLeastOnce()).generate(anyString(), payload.capture());
        assertThat(payload.getValue()).contains("\"requestedFeatures\":[\"ไร้สาย\",\"เงียบ\"]")
                .contains("\"matchedFeatures\":[\"ไร้สาย\",\"เงียบ\"]");
        verify(ollama, never()).generateJson(anyString(), anyString());
    }
}
