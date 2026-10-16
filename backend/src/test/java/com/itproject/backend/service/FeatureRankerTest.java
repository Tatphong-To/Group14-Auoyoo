package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.llm.ProductFeature;
import com.itproject.backend.llm.RecommendationQueryParser.Persona;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ชื่อ/สเปกตามรูปแบบจริงของร้าน (ลิงก์เป็นโดเมนปลอม) */
class FeatureRankerTest {

    private static ProductResponse p(int id, String category, String name, String spec, int price) {
        BigDecimal b = BigDecimal.valueOf(price);
        return new ProductResponse(id, category, "X", name, spec, b, b, "https://shop.example.invalid/" + id, null, "JIB");
    }

    @Test
    void featureMatch_nameOrSpecRow_isFull_descriptionOnly_isPartial() {
        assertThat(ProductFeature.GAMING.match(p(1, "Headphone", "HEADSET (หูฟัง) AULA S608 GAMING", "", 500))).isEqualTo(1.0);
        assertThat(ProductFeature.GAMING.match(p(2, "Headphone", "Headset OKER (SM-350)", "Driver 40mm | Gaming", 500))).isEqualTo(1.0);
        String longText = "หูฟังรุ่นนี้ออกแบบมาให้สวมใส่สบาย เสียงดี เบสแน่น ใช้งานได้หลากหลาย ทั้งดูหนัง ฟังเพลง และเหมาะสำหรับเล่นเกมยาว ๆ ทั้งวัน";
        assertThat(ProductFeature.GAMING.match(p(3, "Headphone", "Headset X", longText, 500))).isEqualTo(0.6);
        assertThat(ProductFeature.GAMING.match(p(4, "Headphone", "Headset X", "3.5mm / 20Hz-20kHz", 500))).isZero();
    }

    @Test
    void ancMeansActiveNoiseCancelling_notMicEnc() {
        assertThat(ProductFeature.NOISE_CANCELLING.match(p(1, "Headphone", "หูฟังไร้สาย Blue Box Sphere Max ANC", "", 1250))).isEqualTo(1.0);
        assertThat(ProductFeature.NOISE_CANCELLING.match(
                p(2, "Headphone", "หูฟังไร้สาย VT VT9603BT", "Bluetooth Headset | Environmental Noise Cancelling | 21 hours", 590))).isZero();
        assertThat(ProductFeature.NOISE_CANCELLING.match(p(3, "Headphone", "HEADSET X", "ไมค์ตัดเสียงรบกวน", 590))).isZero();
    }

    @Test
    void wirelessFromConnectionRow_orName() {
        assertThat(ProductFeature.WIRELESS.match(p(1, "Mouse", "MOUSE X", "Connectivity : Wired USB / 2.4 GHz / Bluetooth", 900))).isEqualTo(1.0);
        assertThat(ProductFeature.WIRELESS.match(p(2, "Mouse", "MOUSE WIRELESS NUBWO NMB037", "", 85))).isEqualTo(1.0);
        assertThat(ProductFeature.WIRELESS.match(p(3, "Mouse", "MOUSE NUBWO NMB-159", "Wired | Optical | 1000 DPI", 80))).isZero();
        assertThat(ProductFeature.BLUETOOTH.match(p(4, "Mouse", "Microsoft Surface Bluetooth Mouse", "", 2190))).isEqualTo(1.0);
    }

    @Test
    void officeNotebook_meansOfficeBundled() {
        assertThat(ProductFeature.OFFICE.match(p(1, "Notebook", "Notebook Asus Vivobook 15",
                "15.6 inch / Intel Core i3 / 8GB DDR4 / 512GB SSD / Win 11 / Office 2024 + MS 365 Basic (1Y)", 15990))).isEqualTo(1.0);
        assertThat(ProductFeature.OFFICE.match(p(2, "Notebook", "Notebook X", "15.6 inch / 8GB / Win 11", 15990))).isZero();
    }

    @Test
    void ranking_featureScoreFirst_thenPriceNearBudget_thenOriginalOrder() {
        List<ProductResponse> pool = List.of(
                p(1, "Headphone", "Headset OKER (SM-350)", "", 120),          // ไม่ตรง ถูกมาก
                p(2, "Headphone", "HEADSET GAMING A", "", 300),                // ตรง ราคา 20% ของงบ
                p(3, "Headphone", "HEADSET GAMING B", "", 1290),               // ตรง ราคา 86% ของงบ
                p(4, "Headphone", "HEADSET GAMING C", "", 1390));              // ตรง ราคา 93% ของงบ (เท่ากับ B -> ลำดับเดิม)
        FeatureRanker.Result r = FeatureRanker.rank(pool, List.of(ProductFeature.GAMING), new BigDecimal("1500"), Persona.NONE);

        assertThat(r.ranked()).extracting(x -> x.product().getId()).containsExactly(3, 4, 2, 1);
        assertThat(r.ranked().get(0).matched()).containsExactly(ProductFeature.GAMING);
        assertThat(r.ranked().get(3).matched()).isEmpty(); // ไม่ตัดทิ้ง เติมท้าย
        assertThat(r.matchCounts()).containsEntry(ProductFeature.GAMING, 3);
    }

    @Test
    void budgetBonus_fullBetween60And100Percent() {
        BigDecimal max = new BigDecimal("1000");
        assertThat(FeatureRanker.budgetBonus(p(1, "Mouse", "a", "", 1000), max)).isEqualTo(0.3);
        assertThat(FeatureRanker.budgetBonus(p(1, "Mouse", "a", "", 600), max)).isEqualTo(0.3);
        assertThat(FeatureRanker.budgetBonus(p(1, "Mouse", "a", "", 300), max)).isEqualTo(0.15);
        assertThat(FeatureRanker.budgetBonus(p(1, "Mouse", "a", "", 300), null)).isZero();
    }

    @Test
    void wireless_atLeastFiveMatches_dropsTheRest() {
        List<ProductResponse> pool = new ArrayList<>();
        for (int i = 1; i <= 5; i++) pool.add(p(i, "Mouse", "MOUSE WIRELESS " + i, "", 200));
        pool.add(p(6, "Mouse", "MOUSE WIRED SILENT", "Wired | Silent", 200));
        FeatureRanker.Result r = FeatureRanker.rank(pool, List.of(ProductFeature.WIRELESS, ProductFeature.SILENT), null, Persona.NONE);
        assertThat(r.ranked()).extracting(x -> x.product().getId()).doesNotContain(6).hasSize(5);
    }

    @Test
    void wireless_fewerThanFiveMatches_keepsTheRestAsFill() {
        List<ProductResponse> pool = List.of(p(1, "Mouse", "MOUSE WIRELESS A", "", 200), p(2, "Mouse", "MOUSE B", "Wired", 200));
        FeatureRanker.Result r = FeatureRanker.rank(pool, List.of(ProductFeature.WIRELESS), null, Persona.NONE);
        assertThat(r.ranked()).extracting(x -> x.product().getId()).containsExactly(1, 2);
    }
}
