package com.itproject.backend.llm;

import java.util.regex.Pattern;

/**
 * ทำความสะอาดคำตอบของ LLM ก่อนส่งให้หน้าเว็บ (หน้าเว็บแสดงเป็นข้อความธรรมดาด้วย {{ }} ไม่ render Markdown)
 */
final class NarrationSanitizer {

    private static final Pattern BOLD_OR_UNDERLINE = Pattern.compile("\\*\\*|__");
    private static final Pattern BACKTICK = Pattern.compile("`");
    private static final Pattern HEADING_PREFIX = Pattern.compile("(?m)^[ \\t]*#{1,6}[ \\t]*");
    // จีน (CJK Unified + Extension A + สัญลักษณ์/วรรคตอน), ญี่ปุ่น (ฮิรางานะ/คาตากานะ), เกาหลี (ฮันกึล), fullwidth forms
    private static final Pattern CJK = Pattern.compile(
            "[\\u3000-\\u303F\\u3040-\\u30FF\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uAC00-\\uD7AF\\uFF00-\\uFFEF]");

    private NarrationSanitizer() {
    }

    /** ตัด **, __, ` และ # นำหน้าบรรทัด — คงเนื้อหาข้อความไว้ทั้งหมด */
    static String stripMarkdown(String text) {
        String s = BOLD_OR_UNDERLINE.matcher(text).replaceAll("");
        s = BACKTICK.matcher(s).replaceAll("");
        s = HEADING_PREFIX.matcher(s).replaceAll("");
        return s.strip();
    }

    static boolean containsCjk(String text) {
        return CJK.matcher(text).find();
    }
}
