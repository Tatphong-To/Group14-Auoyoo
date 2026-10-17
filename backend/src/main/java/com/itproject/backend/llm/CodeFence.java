package com.itproject.backend.llm;

/**
 * ตัด code fence ที่ AI ชอบครอบ JSON มา: "```json\n{...}\n```" -> "{...}"
 * เขียนเป็น loop แทน regex "^```(?:json)?\\s*" / "\\s*```$" — regex ท้ายข้อความช้าแบบกำลังสองเมื่อเจอช่องว่างยาว ๆ
 */
final class CodeFence {

    private static final String FENCE = "```";

    private CodeFence() {
    }

    /** ตัด ``` (หรือ ```json) หน้าข้อความ และ ``` ท้ายข้อความ พร้อมช่องว่างที่ติดกัน — ส่วนที่ไม่มี fence คงเดิม */
    static String strip(String text) {
        String s = text;
        if (s.startsWith(FENCE)) {
            int start = FENCE.length();
            if (s.startsWith("json", start)) {
                start += "json".length();
            }
            while (start < s.length() && isSpace(s.charAt(start))) {
                start++;
            }
            s = s.substring(start);
        }
        if (s.endsWith(FENCE)) {
            int end = s.length() - FENCE.length();
            while (end > 0 && isSpace(s.charAt(end - 1))) {
                end--;
            }
            s = s.substring(0, end);
        }
        return s;
    }

    /** ตรงกับ \s ของ java.util.regex (ไม่รวม Unicode space อื่น) */
    static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r';
    }
}
