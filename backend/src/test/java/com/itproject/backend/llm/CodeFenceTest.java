package com.itproject.backend.llm;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** CodeFence.strip ต้องให้ผลเหมือน regex เดิม: replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "") */
class CodeFenceTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "'```json\n{\"a\":1}\n```' | '{\"a\":1}'",
            "'```\n{\"a\":1}\n```'     | '{\"a\":1}'",
            "'```json{\"a\":1}```'     | '{\"a\":1}'",
            "'{\"a\":1}'               | '{\"a\":1}'",
            "'{\"a\":1}  \n```'        | '{\"a\":1}'",
            "'```json   '              | ''",
            "'```'                     | ''",
            "'```JSON\n{}\n```'        | 'JSON\n{}'",
            "'x ``` y'                 | 'x ``` y'",
    })
    void sameResultAsTheOldRegexes(String in, String expected) {
        // regex เดิมที่ CodeFence มาแทน — ใช้เทียบผลในเทสต์เท่านั้น
        String viaRegex = in.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", ""); // NOSONAR
        assertThat(CodeFence.strip(in)).isEqualTo(expected).isEqualTo(viaRegex);
    }
}
