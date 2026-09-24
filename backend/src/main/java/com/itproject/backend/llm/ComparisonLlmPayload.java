package com.itproject.backend.llm;

import java.util.List;

/** payload ที่ส่งให้ LlmNarrationService สำหรับโหมดเปรียบเทียบ (mode 3) — สร้างจากข้อมูลจริงที่ backend resolve จาก ids แล้วเท่านั้น */
public record ComparisonLlmPayload(List<LlmProductFact> products) {
}
