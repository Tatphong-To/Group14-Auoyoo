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
    // LLM ชอบเขียนเองว่าสินค้าไม่มีแบรนด์ แม้ prompt ห้ามแล้ว: "ไม่ระบุแบรนด์", "ไม่มีข้อมูลแบรนด์", "แบรนด์: ไม่ระบุ", "แบรนด์: -"
    private static final String MISSING_BRAND =
            "(?:ไม่(?:ได้)?(?:ระบุ|มี|ทราบ)(?:ข้อมูล)?(?:ชื่อ)?แบรนด์"
            + "|แบรนด์[ \\t]*(?::[ \\t]*)?(?:ไม่ระบุ|ไม่ทราบ|ไม่มี(?:ข้อมูล)?|-|Unknown))";
    // "... Smart card (ไม่ระบุแบรนด์)" -> "... Smart card"
    private static final Pattern MISSING_BRAND_PAREN =
            Pattern.compile("[ \\t]*\\([ \\t]*" + MISSING_BRAND + "[ \\t]*\\)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // ทั้งบรรทัด "  - แบรนด์: ไม่ระบุ"
    private static final Pattern MISSING_BRAND_LINE =
            Pattern.compile("(?m)^[ \\t]*(?:-[ \\t]*)?" + MISSING_BRAND + "[ \\t]*(?:\\R|\\z)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern MISSING_BRAND_ANYWHERE = Pattern.compile(MISSING_BRAND, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private NarrationSanitizer() {
    }

    /** ตัดข้อความ "ไม่มีแบรนด์" ที่อยู่ในวงเล็บหรือเป็นบรรทัดแยก — ตัดออกได้โดยไม่ทำให้ประโยครอบข้างพัง */
    static String stripMissingBrandNotes(String text) {
        String s = MISSING_BRAND_PAREN.matcher(text).replaceAll("");
        s = MISSING_BRAND_LINE.matcher(s).replaceAll("");
        return s.strip();
    }

    /** ยังมีข้อความ "ไม่มีแบรนด์" หลงอยู่กลางประโยค (ตัดทิ้งเฉย ๆ ไม่ได้) */
    static boolean mentionsMissingBrand(String text) {
        return MISSING_BRAND_ANYWHERE.matcher(text).find();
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
