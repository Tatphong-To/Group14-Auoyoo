package com.itproject.backend.util;

/**
 * ตัดส่วนท้ายของชื่อสินค้าแบบไม่ใช้ regex — regex เดิม ("\\s+-\\s+", "\\s*\\([^)]*\\)\\s*$")
 * ต้องย้อนลองทุกตำแหน่งในช่องว่างยาว ๆ (ช้าแบบกำลังสอง) ส่วนนี้เดินผ่านข้อความรอบเดียว
 * "ช่องว่าง" ตรงกับ \s ของ java.util.regex: space, \t, \n, \u000B, \f, \r
 */
public final class TextCuts {

    private TextCuts() {
    }

    /**
     * ข้อความก่อน " - " ตัวแรก (ช่องว่างกี่ตัวก็ได้รอบขีด) — เท่ากับ s.split("\\s+-\\s+")[0]
     * "RAZER NAGA V3 PRO - BLACK" -> "RAZER NAGA V3 PRO"; ไม่มี " - " -> คืนข้อความเดิม
     */
    public static String beforeSpacedDash(String s) {
        for (int j = 1; j < s.length() - 1; j++) {
            if (s.charAt(j) == '-' && isSpace(s.charAt(j - 1)) && isSpace(s.charAt(j + 1))) {
                int start = j - 1;
                while (start > 0 && isSpace(s.charAt(start - 1))) {
                    start--;
                }
                return s.substring(0, start);
            }
        }
        return s;
    }

    /**
     * ตัดวงเล็บก้อนสุดท้ายท้ายข้อความ (พร้อมช่องว่างรอบ ๆ) —
     * เท่ากับ s.replaceAll("\\s*\\([^)]*\\)\\s*$", ""): "Vivobook 17 (Quiet Blue)" -> "Vivobook 17"
     */
    public static String withoutTrailingParenthesis(String s) {
        int end = s.length();
        while (end > 0 && isSpace(s.charAt(end - 1))) {
            end--;
        }
        if (end == 0 || s.charAt(end - 1) != ')') {
            return s;
        }
        // "(" ที่ใช้ได้ต้องอยู่หลัง ")" ตัวก่อนหน้า (ข้างในห้ามมี ")") — regex เลือกตัวที่อยู่ซ้ายสุด
        int open = s.indexOf('(', s.lastIndexOf(')', end - 2) + 1);
        if (open < 0 || open >= end - 1) {
            return s;
        }
        while (open > 0 && isSpace(s.charAt(open - 1))) {
            open--;
        }
        return s.substring(0, open);
    }

    public static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r';
    }
}
