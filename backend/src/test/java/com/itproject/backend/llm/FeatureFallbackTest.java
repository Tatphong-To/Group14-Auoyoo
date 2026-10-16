package com.itproject.backend.llm;

import com.itproject.backend.exception.LlmBusyException;
import com.itproject.backend.exception.LlmUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** AI สำรองเลือกคุณสมบัติ — mock Ollama ทั้งหมด */
class FeatureFallbackTest {

    private OllamaClient ollama;
    private FeatureFallback fallback;

    @BeforeEach
    void setUp() {
        ollama = mock(OllamaClient.class);
        fallback = new FeatureFallback(ollama, JsonMapper.builder().build());
    }

    @Test
    void picksOnlyFromDictionary_dropsUnknownKeys() {
        when(ollama.generateJson(anyString(), anyString()))
                .thenReturn("{\"features\": [\"noise_cancelling\", \"BASS_BOOST\", \"NOISE_CANCELLING\", \"LIGHTWEIGHT\"]}");
        assertThat(fallback.infer("หูฟังไว้ฟังเพลงตอนนั่งรถไฟ"))
                .containsExactly(ProductFeature.NOISE_CANCELLING, ProductFeature.LIGHTWEIGHT);
    }

    @Test
    void sendsQuestionAndTheDictionaryOnly() {
        when(ollama.generateJson(anyString(), anyString())).thenReturn("{\"features\": []}");
        fallback.infer("เมาส์สำหรับมือเล็ก");
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(ollama).generateJson(eq(FeatureFallback.PROMPT), payload.capture());
        assertThat(payload.getValue()).contains("\"question\":\"เมาส์สำหรับมือเล็ก\"")
                .contains("\"key\":\"GAMING\"").contains("\"key\":\"OFFICE\"");
    }

    @Test
    void atMostThree() {
        when(ollama.generateJson(anyString(), anyString()))
                .thenReturn("{\"features\": [\"GAMING\", \"RGB\", \"MICROPHONE\", \"WIRELESS\"]}");
        assertThat(fallback.infer("x")).hasSize(3);
    }

    @Test
    void errorsAndBadReplies_meanNoFeatures_notACrash() {
        // doThrow/doReturn: stub ซ้ำบน method ที่ตั้งให้โยน exception ไว้แล้ว (when(...) จะเรียก method จริงแล้วโยนออกมา)
        doThrow(new LlmUnavailableException("down")).when(ollama).generateJson(anyString(), anyString());
        assertThat(fallback.infer("x")).isEmpty();

        doThrow(new LlmBusyException("busy")).when(ollama).generateJson(anyString(), anyString());
        assertThat(fallback.infer("x")).isEmpty();

        doReturn("ไม่ใช่ JSON").when(ollama).generateJson(anyString(), anyString());
        assertThat(fallback.infer("x")).isEmpty();

        doReturn("{\"features\": \"GAMING\"}").when(ollama).generateJson(anyString(), anyString());
        assertThat(fallback.infer("x")).isEmpty();
    }
}
