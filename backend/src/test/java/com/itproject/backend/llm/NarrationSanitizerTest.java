package com.itproject.backend.llm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class NarrationSanitizerTest {

    @Test
    void stripsMarkdownButKeepsContent() {
        String llm = """
                ## สินค้าแนะนำ
                1. **Asus Vivobook S16 (Matte Gray)**
                   - ราคา: __32,990__ บาท
                   - รุ่น `S3607CA`
                # สรุป
                เลือกตามงบได้เลย""";

        String cleaned = NarrationSanitizer.stripMarkdown(llm);

        assertThat(cleaned).doesNotContain("**", "__", "`", "#");
        assertThat(cleaned).isEqualTo("""
                สินค้าแนะนำ
                1. Asus Vivobook S16 (Matte Gray)
                   - ราคา: 32,990 บาท
                   - รุ่น S3607CA
                สรุป
                เลือกตามงบได้เลย""");
    }

    @Test
    void leavesPlainTextAndInlineHashesAlone() {
        String plain = "หูฟัง OKER ราคา 120 บาท รองรับ C# และช่อง 3.5mm - ใช้งานทั่วไป";

        assertThat(NarrationSanitizer.stripMarkdown(plain)).isEqualTo(plain);
    }

    @ParameterizedTest
    @ValueSource(strings = {"พร้อม MS 365 Basic 期限为一年。", "ภาษาญี่ปุ่น ひらがな", "カタカナ", "한국어 섞임", "วงเล็บเต็มความกว้าง（ทดสอบ）"})
    void detectsCjk(String text) {
        assertThat(NarrationSanitizer.containsCjk(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ภาษาไทยล้วน ราคา 17,990 บาท", "Intel Core Ultra 5 225H (AI) / 16GB DDR5", "Wi-Fi 6E • 1.5 kg — 16:9"})
    void thaiEnglishAndCommonSymbolsAreNotCjk(String text) {
        assertThat(NarrationSanitizer.containsCjk(text)).isFalse();
    }

    @Test
    void stripsMissingBrandNotesInParenthesesAndOnTheirOwnLine() {
        // รูปแบบที่ qwen3.5 เขียนจริงในชุดทดสอบ A/B (A1-Accessories-2, A5-5 และคำตอบหูฟัง NUBWO)
        String llm = """
                - เครื่องอ่านบัตร Smart card + SIM card (ไม่ระบุแบรนด์) ราคา 660 บาท
                - IN EAR HEADPHONE NUBWO NE01C - WHITE
                  - แบรนด์: ไม่ระบุ
                  - ราคา 89 บาท
                - Card Reader USB-C ( ไม่มีข้อมูลแบรนด์ )""";

        String cleaned = NarrationSanitizer.stripMissingBrandNotes(llm);

        assertThat(cleaned).isEqualTo("""
                - เครื่องอ่านบัตร Smart card + SIM card ราคา 660 บาท
                - IN EAR HEADPHONE NUBWO NE01C - WHITE
                  - ราคา 89 บาท
                - Card Reader USB-C""");
        assertThat(NarrationSanitizer.mentionsMissingBrand(cleaned)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"สินค้านี้ไม่ระบุแบรนด์ แต่ราคาถูก", "รุ่นนี้ไม่มีแบรนด์ ใช้งานทั่วไป", "ไม่ทราบแบรนด์ของสินค้า",
            "ตัวนี้ไม่ได้ระบุชื่อแบรนด์", "แบรนด์ Unknown ราคา 89 บาท"})
    void detectsMissingBrandMidSentence(String text) {
        assertThat(NarrationSanitizer.stripMissingBrandNotes(text)).isEqualTo(text);
        assertThat(NarrationSanitizer.mentionsMissingBrand(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"แบรนด์ NUBWO ราคา 89 บาท", "แบรนด์: ASUS", "ไม่มีสาย ใช้แบตในตัว", "ระบุรุ่น S3607CA"})
    void realBrandMentionsAreKept(String text) {
        assertThat(NarrationSanitizer.stripMissingBrandNotes(text)).isEqualTo(text);
        assertThat(NarrationSanitizer.mentionsMissingBrand(text)).isFalse();
    }
}
