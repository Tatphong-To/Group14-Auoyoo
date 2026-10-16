package com.itproject.backend.llm;

import com.itproject.backend.dto.CompareAnalysisDtos;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.exception.CompareAnalysisFailedException;
import com.itproject.backend.exception.LlmUnavailableException;
import com.itproject.backend.service.BrandResolver;
import com.itproject.backend.service.CategoryService;
import com.itproject.backend.service.CompareService;
import com.itproject.backend.service.ProductService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** AI ถูก mock ทั้งหมด (ไม่เรียก Ollama จริง) — ลิงก์ร้านเป็นโดเมนปลอม */
class CompareAnalysisServiceTest {

    private OllamaClient ollama;
    private ProductService productService;
    private MutableClock clock;
    private CompareAnalysisService service;

    private static final String GOOD = """
            {"overview":"GALAX RTX 5060 ราคา ฿14,800 ถูกกว่า ส่วน XYZ RX 9060 XT มีหน่วยความจำมากกว่า",
             "products":[
               {"key":"A","strengths":["ราคาถูกกว่า","หน่วยความจำ GDDR7"],"caveats":["หน่วยความจำ 8 GB"],"suitedFor":"เล่นเกม Full HD"},
               {"key":"B","strengths":["หน่วยความจำ 16 GB"],"caveats":["ไม่มีข้อมูลพอร์ตจอ"],"suitedFor":"งานที่ใช้หน่วยความจำมาก"}],
             "recommendation":{"key":"A","reason":"ราคา ฿14,800 ถูกกว่า"},
             "scenarios":[{"if":"ถ้าคุณเน้นราคา","choose":"A"},{"if":"ถ้าคุณต้องการหน่วยความจำมาก","choose":"B"},{"if":"x","choose":"Z"}],
             "bestValue":"A","topSpec":"B"}
            """;

    private static ProductResponse product(int id, String category, String name, String spec, int price) {
        // แบรนด์ผ่าน BrandResolver เหมือน ProductResponse.from (ร้านไม่ระบุ -> หาจากชื่อ)
        ProductResponse p = new ProductResponse(id, category, BrandResolver.resolve("Unknown", name), name, spec, BigDecimal.valueOf(price), BigDecimal.valueOf(price),
                "https://shop.example.invalid/" + id, null, "JIB");
        p.setPriceAsOf(LocalDate.of(2026, 10, 1 + id));
        return p;
    }

    private static final ProductResponse GPU_A = product(1, "Computer Hardware",
            "VGA (การ์ดแสดงผล) GALAX GEFORCE RTX 5060 - 8GB GDDR7", "• หน่วยความจำ : 8GB GDDR7", 14800);
    private static final ProductResponse GPU_B = product(2, "Computer Hardware",
            "VGA (การ์ดแสดงผล) XYZ RADEON RX 9060 XT - 16GB GDDR6", "16GB GDDR6", 15900);
    private static final ProductResponse MOUSE = product(3, "Mouse", "MOUSE (เมาส์) XYZ M1", "1000 DPI", 590);

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-15T03:00:00Z");

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @BeforeEach
    void setUp() {
        ollama = mock(OllamaClient.class);
        productService = mock(ProductService.class);
        CategoryService categories = mock(CategoryService.class);
        when(categories.menuGroupsByProductCategory()).thenReturn(Map.of(
                "Computer Hardware", new CategoryService.MenuGroup("Computer Hardware", "ฮาร์ดแวร์คอมพิวเตอร์"),
                "Mouse", new CategoryService.MenuGroup("Mouse", "เมาส์")));
        when(productService.compareProducts(List.of(1, 2))).thenReturn(List.of(GPU_A, GPU_B));
        when(productService.compareProducts(List.of(2, 1))).thenReturn(List.of(GPU_B, GPU_A));
        when(productService.compareProducts(List.of(1, 3))).thenReturn(List.of(GPU_A, MOUSE));
        clock = new MutableClock();
        service = new CompareAnalysisService(ollama, new CompareService(productService, categories), JsonMapper.builder().build(), clock);
    }

    @Test
    void analysis_mapsKeysToProductIds_andDropsUnknownScenario() {
        when(ollama.generateJson(anyString(), anyString())).thenReturn(GOOD);

        CompareAnalysisDtos.Analysis a = service.analyze(List.of(1, 2), false);

        assertThat(a.sameKind()).isTrue();
        assertThat(a.overview()).contains("฿14,800");
        assertThat(a.products()).extracting(CompareAnalysisDtos.ProductNote::id).containsExactly(1, 2);
        assertThat(a.products().get(0).strengths()).containsExactly("ราคาถูกกว่า", "หน่วยความจำ GDDR7");
        assertThat(a.recommendation().id()).isEqualTo(1);
        assertThat(a.scenarios()).extracting(CompareAnalysisDtos.Scenario::productId).containsExactly(1, 2);
        assertThat(a.bestValueId()).isEqualTo(1);
        assertThat(a.topSpecId()).isEqualTo(2);
        assertThat(a.dataAsOf()).isEqualTo(LocalDate.of(2026, 10, 3));
        assertThat(a.cached()).isFalse();
    }

    @Test
    void payload_isDbDataOnly_withShortNamesAndComputedFacts() {
        when(ollama.generateJson(anyString(), anyString())).thenReturn(GOOD);
        service.analyze(List.of(1, 2), false);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(ollama).generateJson(eq(CompareAnalysisService.ANALYSIS_PROMPT), payload.capture());
        assertThat(payload.getValue())
                .contains("\"shortName\":\"GALAX GEFORCE RTX 5060\"")
                .contains("\"price\":\"฿14,800\"")
                .contains("\"cheapest\":[\"A\"]")
                .contains("\"bestBySpec\":{\"หน่วยความจำ\":[\"B\"]}")
                .contains("\"brand\":\"GALAX\"")
                // แบรนด์ที่หาไม่เจอไม่ส่งไป (ไม่ให้ AI เขียน "Unknown")
                .doesNotContain("Unknown");
    }

    @Test
    void invalidJson_retriesOnce_thenSucceeds() {
        when(ollama.generateJson(anyString(), anyString())).thenReturn("ไม่ใช่ JSON").thenReturn(GOOD);
        assertThat(service.analyze(List.of(1, 2), false).recommendation().id()).isEqualTo(1);
        verify(ollama, times(2)).generateJson(anyString(), anyString());
    }

    @Test
    void wrongStructureTwice_failsWithMessage() {
        when(ollama.generateJson(anyString(), anyString())).thenReturn("{\"overview\":\"x\",\"products\":[]}");
        assertThatThrownBy(() -> service.analyze(List.of(1, 2), false))
                .isInstanceOf(CompareAnalysisFailedException.class).hasMessage("วิเคราะห์ไม่สำเร็จ");
        verify(ollama, times(2)).generateJson(anyString(), anyString());
    }

    @Test
    void ollamaDownTwice_fails() {
        when(ollama.generateJson(anyString(), anyString())).thenThrow(new LlmUnavailableException("down"));
        assertThatThrownBy(() -> service.analyze(List.of(1, 2), false)).isInstanceOf(CompareAnalysisFailedException.class);
        verify(ollama, times(2)).generateJson(anyString(), anyString());
    }

    @Test
    void inventedPrice_isRejected() {
        String invented = GOOD.replace("\"reason\":\"ราคา ฿14,800 ถูกกว่า\"", "\"reason\":\"ราคาเพียง 9,990 บาท\"");
        when(ollama.generateJson(anyString(), anyString())).thenReturn(invented);
        assertThatThrownBy(() -> service.analyze(List.of(1, 2), false)).isInstanceOf(CompareAnalysisFailedException.class);
    }

    @Test
    void cache_perProductSet_anyOrder_untilTtl_orRefresh() {
        when(ollama.generateJson(anyString(), anyString())).thenReturn(GOOD);
        service.analyze(List.of(1, 2), false);

        CompareAnalysisDtos.Analysis again = service.analyze(List.of(2, 1), false);
        assertThat(again.cached()).isTrue();
        verify(ollama, times(1)).generateJson(anyString(), anyString());

        service.analyze(List.of(1, 2), true);
        verify(ollama, times(2)).generateJson(anyString(), anyString());

        clock.now = clock.now.plus(CompareAnalysisService.CACHE_TTL).plus(Duration.ofMinutes(1));
        assertThat(service.analyze(List.of(1, 2), false).cached()).isFalse();
        verify(ollama, times(3)).generateJson(anyString(), anyString());
    }

    @Test
    void differentKinds_noRecommendationEvenIfAiSendsOne() {
        String reply = """
                {"overview":"สินค้าต่างประเภทกัน จึงเปรียบเทียบกันตรง ๆ ไม่ได้",
                 "products":[{"key":"A","strengths":["หน่วยความจำ 8 GB"],"caveats":[],"suitedFor":"เล่นเกม"},
                             {"key":"B","strengths":["1,000 DPI"],"caveats":["ไม่มีข้อมูลการเชื่อมต่อ"],"suitedFor":"งานทั่วไป"}],
                 "recommendation":{"key":"A","reason":"x"},"scenarios":[{"if":"ถ้าคุณ","choose":"A"}],"bestValue":"A","topSpec":"A"}
                """;
        when(ollama.generateJson(anyString(), anyString())).thenReturn(reply);

        CompareAnalysisDtos.Analysis a = service.analyze(List.of(1, 3), false);

        assertThat(a.sameKind()).isFalse();
        assertThat(a.recommendation()).isNull();
        assertThat(a.scenarios()).isEmpty();
        assertThat(a.bestValueId()).isNull();
        assertThat(a.products()).hasSize(2);
    }

    @Test
    void ask_answersFromDataOnly_andRejectsInventedPrice() {
        when(ollama.generate(anyString(), anyString())).thenReturn("**XYZ RX 9060 XT** มีหน่วยความจำ 16 GB");
        assertThat(service.ask(List.of(1, 2), "ตัวไหนเหมาะกับตัดต่อวิดีโอ").answer()).isEqualTo("XYZ RX 9060 XT มีหน่วยความจำ 16 GB");

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(ollama).generate(eq(CompareAnalysisService.ASK_PROMPT), payload.capture());
        assertThat(payload.getValue()).contains("\"question\":\"ตัวไหนเหมาะกับตัดต่อวิดีโอ\"");

        when(ollama.generate(anyString(), anyString())).thenReturn("ราคา 1,000 บาท");
        assertThatThrownBy(() -> service.ask(List.of(1, 2), "ราคา")).isInstanceOf(CompareAnalysisFailedException.class)
                .hasMessage("ตอบคำถามไม่สำเร็จ");
        verify(ollama, never()).generateJson(anyString(), anyString());
    }

    @Test
    void shortName_dropsTypePrefixAndColor() {
        assertThat(CompareAnalysisService.shortName("WIRELESS MOUSE (เมาส์ไร้สาย) RAZER NAGA V3 PRO - BLACK")).isEqualTo("RAZER NAGA V3 PRO");
        assertThat(CompareAnalysisService.shortName("Notebook Asus Vivobook 17 X1704MA-AU536WA (Quiet Blue)"))
                .isEqualTo("Notebook Asus Vivobook 17 X1704MA-AU536WA");
    }
}
