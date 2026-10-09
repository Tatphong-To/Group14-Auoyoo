package com.itproject.backend.llm;

import com.itproject.backend.dto.ProductResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class LlmProductFactTest {

    // ทั้ง 5 รูปแบบที่พบจริงใน DB (โน้ตบุ๊ก 163 รายการ) — LLM เคยอ่าน "(1Y)" เป็น "รับประกัน 1 ปี"
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Win 11 / Office 2024 + MS 365 Basic (1Y)  | Win 11 / Office 2024 + MS 365 Basic (สมาชิก 1 ปี)
            Win 11 / Office 2024 + MS365 Basic (1Y)   | Win 11 / Office 2024 + MS365 Basic (สมาชิก 1 ปี)
            Win 11 / Home 2024 + MS 365 Basic (1Y)    | Win 11 / Home 2024 + MS 365 Basic (สมาชิก 1 ปี)
            Win 11 / Office 2024 + MS 365 (1Y)        | Win 11 / Office 2024 + MS 365 (สมาชิก 1 ปี)
            Win 11 / Office 2024 + MS Basic (1Y)      | Win 11 / Office 2024 + MS Basic (สมาชิก 1 ปี)
            """)
    void msSubscriptionYears_areSpelledOutAsSubscription(String spec, String expected) {
        assertThat(LlmProductFact.clarifySubscriptionTerms(spec.strip())).isEqualTo(expected.strip());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Warranty : 1 Year
            MSI GF63 Thin (2Y)
            Bluetooth 5.3 | 30mm Drivers | Up to 30H Battery
            RAMS 16GB (1Y)
            """)
    void otherSpecs_areUntouched(String spec) {
        assertThat(LlmProductFact.clarifySubscriptionTerms(spec.strip())).isEqualTo(spec.strip());
    }

    @Test
    void nullSpecification_staysNull() {
        assertThat(LlmProductFact.clarifySubscriptionTerms(null)).isNull();
    }

    @Test
    void from_rewritesOnlyTheLlmCopy() {
        ProductResponse p = new ProductResponse(1, "Notebook", "ASUS", "ASUS Vivobook", "Office 2024 + MS 365 Basic (1Y)",
                new BigDecimal("18990"), new BigDecimal("18990"), null, null, null);

        LlmProductFact fact = LlmProductFact.from(p);

        assertThat(fact.specification()).isEqualTo("Office 2024 + MS 365 Basic (สมาชิก 1 ปี)");
        assertThat(p.getSpecification()).isEqualTo("Office 2024 + MS 365 Basic (1Y)"); // หน้าเว็บยังเห็นสเปกเดิม
    }
}
