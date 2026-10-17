package com.itproject.backend.util;

import java.util.Random;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TextCuts ต้องให้ผลเหมือน regex เดิมทุกกรณี — ทดสอบด้วยตัวอย่างจริงและข้อความสุ่ม (seed คงที่) */
class TextCutsTest {

    // regex เดิมที่ TextCuts มาแทน — เก็บไว้เทียบผลในเทสต์เท่านั้น (ไม่ได้ใช้ในโค้ดจริง)
    private static final Pattern OLD_DASH = Pattern.compile("\\s+-\\s+"); // NOSONAR
    private static final Pattern OLD_PAREN = Pattern.compile("\\s*\\([^)]*\\)\\s*$"); // NOSONAR
    private static final char[] ALPHABET = {' ', ' ', '\t', '-', '-', '(', ')', 'a', 'b', 'ก'};

    @Test
    void beforeSpacedDash_examples() {
        assertThat(TextCuts.beforeSpacedDash("RAZER NAGA V3 PRO - BLACK")).isEqualTo("RAZER NAGA V3 PRO");
        assertThat(TextCuts.beforeSpacedDash("A   -   B - C")).isEqualTo("A");
        assertThat(TextCuts.beforeSpacedDash("X-Y - Z")).isEqualTo("X-Y");
        assertThat(TextCuts.beforeSpacedDash("NO DASH")).isEqualTo("NO DASH");
    }

    @Test
    void withoutTrailingParenthesis_examples() {
        assertThat(TextCuts.withoutTrailingParenthesis("Asus Vivobook 17 X1704MA (Quiet Blue)")).isEqualTo("Asus Vivobook 17 X1704MA");
        assertThat(TextCuts.withoutTrailingParenthesis("A (b) c (d)  ")).isEqualTo("A (b) c");
        assertThat(TextCuts.withoutTrailingParenthesis("a (b (c)")).isEqualTo("a");
        assertThat(TextCuts.withoutTrailingParenthesis("A (b) c")).isEqualTo("A (b) c");
    }

    @Test
    void sameResultAsTheOldRegexesOnRandomText() {
        Random random = new Random(20261017);
        for (int i = 0; i < 20_000; i++) {
            String s = randomText(random);
            String[] parts = OLD_DASH.split(s);
            String oldDash = parts.length == 0 ? "" : parts[0]; // split ตัดสตริงว่างท้ายออก -> " - " ได้ array ว่าง
            assertThat(TextCuts.beforeSpacedDash(s)).as("dash: [%s]", s).isEqualTo(oldDash);
            assertThat(TextCuts.withoutTrailingParenthesis(s)).as("paren: [%s]", s)
                    .isEqualTo(OLD_PAREN.matcher(s).replaceAll(""));
        }
    }

    private static String randomText(Random random) {
        StringBuilder sb = new StringBuilder();
        int length = random.nextInt(14);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
