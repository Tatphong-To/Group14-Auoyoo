package com.itproject.backend.llm;

import com.itproject.backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** ตัวกรองคำตอบของ LLM: Markdown, CJK, และแบรนด์ที่ไม่มีใน payload — mock OllamaClient ไม่ต้องมี Ollama */
class LlmNarrationServiceTest {

    private static final String FALLBACK_PREFIX = "จากข้อมูลที่มี พบสินค้าที่เกี่ยวข้องดังนี้";

    private OllamaClient ollamaClient;
    private ProductRepository productRepository;
    private LlmNarrationService service;

    private final LlmProductFact asusWithOffice = new LlmProductFact(
            "Notebook Asus Vivobook S16 S3607CA-RP519WA (Matte Gray)", "ASUS", "Notebook",
            new BigDecimal("32990.0"), new BigDecimal("32990.0"),
            "16.0 inch / Intel Core Ultra 5 225H (AI) / 16GB DDR5 / 512GB SSD / Win 11 / Office 2024 + MS 365 Basic (1Y)");

    @BeforeEach
    void setUp() {
        ollamaClient = mock(OllamaClient.class);
        productRepository = mock(ProductRepository.class);
        // แบรนด์โน้ตบุ๊กจริงใน DB มี MICROSOFT และ HP ด้วย — เคยทำให้ "Microsoft Office" ในสเปกโดนตัดทิ้ง
        when(productRepository.countBrandsByCategories(anyList())).thenReturn(List.of(
                brand("ASUS"), brand("HP"), brand("MICROSOFT"), brand("LENOVO"), brand("Unknown")));
        service = new LlmNarrationService(ollamaClient, productRepository, JsonMapper.builder().build());
    }

    private String explain(String llmAnswer, LlmProductFact... products) {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn(llmAnswer);
        return service.explainComparison(new ComparisonLlmPayload(List.of(products)));
    }

    @Test
    void llmDisabled_usesTemplatedTextWithoutCallingOllama() {
        when(ollamaClient.isDisabled()).thenReturn(true);

        String result = service.explainComparison(new ComparisonLlmPayload(List.of(asusWithOffice)));

        assertThat(result).startsWith(FALLBACK_PREFIX).contains("32,990 บาท");
        org.mockito.Mockito.verify(ollamaClient, org.mockito.Mockito.never()).generate(anyString(), anyString());
    }

    @Test
    void ollamaUnreachable_usesTemplatedText() {
        when(ollamaClient.generate(anyString(), anyString()))
                .thenThrow(new com.itproject.backend.exception.LlmUnavailableException("connect timed out"));

        assertThat(service.explainComparison(new ComparisonLlmPayload(List.of(asusWithOffice))))
                .startsWith(FALLBACK_PREFIX).contains("32,990 บาท");
    }

    @Test
    void ollamaBusy_usesTemplatedText() {
        when(ollamaClient.generate(anyString(), anyString()))
                .thenThrow(new com.itproject.backend.exception.LlmBusyException("All Ollama slots are in use"));

        assertThat(service.explainComparison(new ComparisonLlmPayload(List.of(asusWithOffice))))
                .startsWith(FALLBACK_PREFIX);
    }

    @Test
    void brandThatAppearsInPayloadSpec_isAllowed() {
        String answer = "Asus Vivobook S16 มาพร้อม Microsoft Office 2024 และ Microsoft 365 Basic 1 ปี";

        assertThat(explain(answer, asusWithOffice)).isEqualTo(answer);
    }

    @Test
    void brandWrittenLiterallyInPayload_isAllowed() {
        LlmProductFact surface = new LlmProductFact("Notebook Microsoft Surface Laptop 7", "SURFACE", "Notebook",
                new BigDecimal("45900"), null, "13.8 inch / Snapdragon X Plus");

        String answer = "Microsoft Surface Laptop 7 ราคา 45,900 บาท";
        assertThat(explain(answer, surface)).isEqualTo(answer);
    }

    @Test
    void microsoftWithoutAnyOfficeOrWindowsInPayload_triggersFallback() {
        LlmProductFact mouse = new LlmProductFact("MOUSE NUBWO NM157 PINK", "NUBWO", "Notebook",
                new BigDecimal("90"), null, "USB / DPI 1600 / 4 Buttons");

        assertThat(explain("เมาส์ NUBWO ใช้คู่กับ Microsoft Surface ได้ดี", mouse)).startsWith(FALLBACK_PREFIX);
    }

    @Test
    void brandFromDbThatIsNotInPayload_triggersFallback() {
        String result = explain("Asus รุ่นนี้ดี แต่ถ้าชอบ Lenovo ก็มีรุ่นคล้ายกัน", asusWithOffice);

        assertThat(result).startsWith(FALLBACK_PREFIX).contains("32,990 บาท").doesNotContain("Lenovo");
    }

    @Test
    void wellKnownBrandNotInDbAtAll_triggersFallback() {
        String result = explain("ถ้างบถึงแนะนำ Apple MacBook Air แทน", asusWithOffice);

        assertThat(result).startsWith(FALLBACK_PREFIX);
    }

    @Test
    void shortBrandHpOnlyMatchesWholeWord() {
        String answer = "Asus Vivobook S16 เหมาะกับงานเขียน php และ http server เบา ๆ";

        assertThat(explain(answer, asusWithOffice)).isEqualTo(answer);
    }

    @Test
    void shortBrandHpAsWholeWordNotInPayload_triggersFallback() {
        assertThat(explain("Asus รุ่นนี้ หรือจะเลือก HP ก็ได้", asusWithOffice)).startsWith(FALLBACK_PREFIX);
    }

    @Test
    void cjkInAnswer_triggersFallbackWithoutCallingLlmAgain() {
        String result = explain("Asus Vivobook S16 พร้อม MS 365 Basic 期限为一年。", asusWithOffice);

        assertThat(result).startsWith(FALLBACK_PREFIX).contains("Matte Gray");
        org.mockito.Mockito.verify(ollamaClient, org.mockito.Mockito.times(1)).generate(anyString(), anyString());
    }

    @Test
    void markdownIsStrippedFromAcceptedAnswer() {
        String result = explain("**Asus Vivobook S16**\n## ราคา\n32,990 บาท", asusWithOffice);

        assertThat(result).isEqualTo("Asus Vivobook S16\nราคา\n32,990 บาท");
    }

    @Test
    void emptyPayload_stillCatchesInventedBrand() {
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("ไม่มีสินค้า ลองดู Apple แทนไหม");

        String result = service.explainRecommendation(new RecommendationLlmPayload("หมวด Monitor", null, List.of()));

        assertThat(result).isEqualTo("ไม่พบสินค้าที่ตรงกับเงื่อนไขในขณะนี้");
    }

    @Test
    void placeholderBrandUnknown_isNotSentToLlm() {
        LlmProductFact noBrand = LlmProductFact.from(new com.itproject.backend.dto.ProductResponse(
                1, "Headphone", "Unknown", "IN EAR HEADPHONE NUBWO NE01C - WHITE", "USB-C connection",
                new BigDecimal("89"), new BigDecimal("89"), null, null, null));
        when(ollamaClient.generate(anyString(), anyString())).thenReturn("- NUBWO NE01C ราคา 89 บาท");

        service.explainRecommendation(new RecommendationLlmPayload("หมวด Headphone", null, List.of(noBrand)));

        org.mockito.ArgumentCaptor<String> payloadJson = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(ollamaClient).generate(anyString(), payloadJson.capture());
        assertThat(noBrand.brand()).isNull();
        assertThat(payloadJson.getValue()).doesNotContain("Unknown").doesNotContain("\"brand\"");
    }

    @Test
    void fallbackWithoutBrand_doesNotMentionBrand() {
        LlmProductFact noBrand = new LlmProductFact("IN EAR HEADPHONE NUBWO NE01C - WHITE", null, "Headphone",
                new BigDecimal("89"), null, "USB-C connection");

        assertThat(explain("回答", noBrand))
                .isEqualTo(FALLBACK_PREFIX + ": IN EAR HEADPHONE NUBWO NE01C - WHITE (89 บาท)");
    }

    @Test
    void missingBrandNoteInParentheses_isRemovedAndRestOfAnswerKept() {
        LlmProductFact reader = new LlmProductFact("Smart Card Reader DRAGON DBT-168", null, "Accessories",
                new BigDecimal("660"), null, "USB 2.0 / เครื่องอ่านบัตร Smart card + SIM card");

        String result = explain("- Smart Card Reader DRAGON DBT-168 ราคา 660 บาท สเปก USB 2.0 (ไม่ระบุแบรนด์)\n"
                + "  - แบรนด์: ไม่ระบุ", reader);

        assertThat(result).isEqualTo("- Smart Card Reader DRAGON DBT-168 ราคา 660 บาท สเปก USB 2.0")
                .doesNotContain("ไม่ระบุแบรนด์").doesNotContain("ไม่มีแบรนด์");
    }

    @Test
    void missingBrandMidSentence_triggersFallbackWithoutBrandWording() {
        LlmProductFact reader = new LlmProductFact("Smart Card Reader DRAGON DBT-168", null, "Accessories",
                new BigDecimal("660"), null, "USB 2.0");

        String result = explain("เครื่องอ่านบัตรตัวนี้ไม่มีแบรนด์ แต่ราคา 660 บาท", reader);

        assertThat(result).startsWith(FALLBACK_PREFIX)
                .doesNotContain("ไม่ระบุแบรนด์").doesNotContain("ไม่มีแบรนด์");
    }

    private static ProductRepository.BrandCount brand(String name) {
        return new ProductRepository.BrandCount() {
            @Override public String getBrand() { return name; }
            @Override public Long getCount() { return 1L; }
        };
    }
}
