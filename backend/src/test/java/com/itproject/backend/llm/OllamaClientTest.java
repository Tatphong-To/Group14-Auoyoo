package com.itproject.backend.llm;

import com.itproject.backend.exception.LlmUnavailableException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OllamaClientTest {

    @Test
    void unreachableOllama_throwsLlmUnavailable() {
        // port 1 ไม่มีอะไรฟังอยู่ -> connection refused ทันที (จำลอง Ollama ไม่ได้เปิด)
        OllamaClient client = new OllamaClient("http://127.0.0.1:1", "qwen2.5:7b", 2000);

        assertThatThrownBy(() -> client.generate("system", "{}"))
                .isInstanceOf(LlmUnavailableException.class);
    }
}
