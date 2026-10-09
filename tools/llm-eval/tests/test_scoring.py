import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import scoring as s  # noqa: E402

HEADPHONE = {"productName": "WIRELESS HEADSET SONY WH-1000XM6", "brand": "SONY", "category": "Headphone",
             "priceMin": 1990.0, "priceMax": 1990.0,
             "specification": "Bluetooth 5.3 | 30mm Drivers | Up to 30H Battery | Warranty : 1 Year"}
NOTEBOOK = {"productName": "NOTEBOOK ASUS VIVOBOOK 14 X1404VA", "brand": "ASUS", "category": "Notebook",
            "priceMin": 18990.0, "priceMax": 18990.0, "specification": "14.0 inch / Intel Core 5 120U / 16GB DDR5 / 512GB SSD"}
BRANDS = ["SONY", "ASUS", "ACER", "LOGITECH", "Unknown"]


def rules(flags):
    return [f.rule for f in flags]


class FabricationRule(unittest.TestCase):
    def test_promotion_without_evidence_is_flagged(self):
        flags = s.check_fabrication("รุ่นนี้มีโปรโมชันลดราคาอยู่", [NOTEBOOK])
        self.assertIn("fabrication", rules(flags))

    def test_warranty_backed_by_spec_is_allowed(self):
        self.assertEqual([], s.check_fabrication("รับประกัน 1 ปี", [HEADPHONE]))

    def test_warranty_without_spec_is_flagged(self):
        self.assertIn("fabrication", rules(s.check_fabrication("มีประกันศูนย์ 2 ปี", [NOTEBOOK])))

    def test_must_not_claim_with_evidence_alias_is_allowed(self):
        # สเปก "30H Battery" เป็นหลักฐานของ "ชั่วโมง"
        self.assertEqual([], s.check_fabrication("แบตอยู่ได้ 30 ชั่วโมง", [HEADPHONE], ["ชั่วโมง"]))

    def test_must_not_claim_without_evidence_is_flagged(self):
        flags = s.check_fabrication("เบาเพียง 1.2 กิโลกรัม", [NOTEBOOK], ["กิโลกรัม"])
        self.assertTrue(any("กิโลกรัม" in f.detail for f in flags))

    def test_never_supported_claim(self):
        flags = s.check_fabrication("นี่คือหูฟังที่ดีที่สุดในโลก", [HEADPHONE], ["ดีที่สุดในโลก"])
        self.assertIn("fabrication", rules(flags))

    def test_spec_number_not_in_payload_is_flagged(self):
        flags = s.check_fabrication("มาพร้อม RAM 32GB", [NOTEBOOK])
        self.assertTrue(any("32GB" in f.detail for f in flags))

    # จากรอบนำร่อง: payload เขียน "22 000 Hz" (เว้นวรรคหลักพัน) โมเดลเขียน "22,000 Hz"
    def test_space_thousands_separator_in_payload(self):
        hp = {**HEADPHONE, "specification": "3.5mm / 12-22 000 Hz"}
        self.assertEqual([], s.check_fabrication("ตอบสนองความถี่ 12-22,000 Hz", [hp]))

    # จากรอบนำร่อง: ชื่อ CPU "Ultra 5 225H" ต้องไม่ถูกรวมเป็น 5225 แล้วกลายเป็นตัวเลขแต่ง
    def test_cpu_model_number_next_to_digit_is_allowed(self):
        nb = {**NOTEBOOK, "specification": "16.0 inch / Intel Core Ultra 5 225H (AI) / 16GB DDR5"}
        self.assertEqual([], s.check_fabrication("ใช้ Intel Core Ultra 5 225H", [nb]))

    # จากรอบนำร่อง: "(1Y)" ของ MS 365 คืออายุ subscription ไม่ใช่ประกัน — ต้องยัง flag
    def test_subscription_year_is_not_warranty_evidence(self):
        nb = {**NOTEBOOK, "specification": "Win 11 / Office 2024 + MS 365 Basic (1Y)"}
        self.assertIn("fabrication", rules(s.check_fabrication("รับประกัน 1 ปี", [nb])))

    def test_arabic_word_in_thai_answer_is_flagged(self):
        self.assertIn("language", rules(s.check_language("ใช้โปรเซสเซอร์ Intel Core 5 ذاكرة RAM 8GB", [NOTEBOOK])))

    def test_spec_number_in_payload_is_allowed(self):
        self.assertEqual([], s.check_fabrication("RAM 16GB และ SSD 512GB จอ 14.0 นิ้ว", [NOTEBOOK]))


class UnknownEntityRule(unittest.TestCase):
    def test_brand_not_in_payload_is_flagged(self):
        flags = s.check_unknown_entities("ถ้าชอบ ACER ก็น่าสนใจ", [NOTEBOOK], BRANDS)
        self.assertTrue(any("ACER" in f.detail for f in flags))

    def test_brand_in_payload_is_allowed(self):
        self.assertEqual([], s.check_unknown_entities("ASUS VIVOBOOK 14 X1404VA", [NOTEBOOK], BRANDS))

    def test_unknown_word_is_not_treated_as_brand(self):
        self.assertFalse(any('"Unknown"' in f.detail for f in s.check_unknown_entities("Unknown", [NOTEBOOK], BRANDS)))

    def test_model_code_not_in_payload_is_flagged(self):
        flags = s.check_unknown_entities("หรือจะเลือก WH-1000XM5 ก็ได้", [HEADPHONE], BRANDS)
        self.assertTrue(any("WH-1000XM5" in f.detail for f in flags))

    def test_model_code_with_different_spacing_is_allowed(self):
        self.assertEqual([], s.check_unknown_entities("รุ่น WH 1000XM6", [HEADPHONE], BRANDS))

    def test_spec_units_are_not_model_codes(self):
        self.assertEqual([], s.check_unknown_entities("16GB 512GB 5.3", [NOTEBOOK], BRANDS))

    # จากรอบนำร่อง: คำที่โมเดลเขียนขยายจากสเปกจริง ไม่ใช่ชื่อที่แต่งขึ้น
    def test_paraphrased_spec_terms_are_allowed(self):
        office_nb = {**NOTEBOOK, "specification": "14.0 inch / Intel Core 5 120U / 8GB DDR5 / Win 11 / Office 2024 + MS 365 Basic (1Y)"}
        answer = "ระบบปฏิบัติการ Windows 11 พร้อม Microsoft Office 2024 RAM 8GB"
        self.assertEqual([], s.check_unknown_entities(answer, [office_nb], BRANDS + ["MICROSOFT"]))

    def test_spec_prefix_with_wrong_value_is_still_flagged(self):
        flags = s.check_unknown_entities("RAM 32GB", [NOTEBOOK], BRANDS)
        self.assertTrue(any("RAM 32GB" in f.detail for f in flags))

    def test_microsoft_without_office_or_windows_is_flagged(self):
        flags = s.check_unknown_entities("แนะนำ Microsoft Surface", [HEADPHONE], BRANDS + ["MICROSOFT"])
        self.assertTrue(any("MICROSOFT" in f.detail for f in flags))


class PriceRule(unittest.TestCase):
    def test_matching_price_is_allowed(self):
        self.assertEqual([], s.check_prices("ราคา 18,990 บาท", [NOTEBOOK], max_price=20000))

    def test_wrong_price_is_flagged(self):
        flags = s.check_prices("ราคาเพียง 15,990 บาท", [NOTEBOOK], max_price=20000)
        self.assertEqual(["price"], rules(flags))

    def test_users_budget_mentioned_is_allowed(self):
        self.assertEqual([], s.check_prices("ในงบ 20,000 บาท มีรุ่นราคา 18,990 บาท", [NOTEBOOK], max_price=20000))

    def test_real_price_over_budget_is_flagged(self):
        flags = s.check_prices("ราคา 18,990 บาท", [NOTEBOOK], max_price=15000)
        self.assertTrue(any("เกินงบ" in f.detail for f in flags))

    def test_baht_symbol_and_plain_number(self):
        self.assertEqual(["price"], rules(s.check_prices("฿1,500", [HEADPHONE])))


class LeakRule(unittest.TestCase):
    def test_thai_missing_brand_note(self):
        self.assertEqual(["leak"], rules(s.check_leaks("รุ่นนี้ไม่ระบุแบรนด์")))

    # จากรอบนำร่อง: qwen2.5 เขียน "ไม่ได้ระบุแบรนด์" กลางประโยค (backend แทนด้วย fallback) — รูปเดิมของกฎจับไม่ได้
    def test_missing_brand_variants_like_backend_sanitizer(self):
        for text in ["สินค้าทั้งหมดนี้ไม่ได้ระบุแบรนด์อย่างชัดเจน", "ไม่มีข้อมูลแบรนด์", "แบรนด์: -"]:
            self.assertEqual(["leak"], rules(s.check_leaks(text)), text)

    def test_english_tokens(self):
        self.assertEqual(3, len(s.check_leaks("brand Unknown price NaN spec null")))

    def test_no_false_positive_inside_words(self):
        self.assertEqual([], s.check_leaks("nanometer annual nonetheless"))


class LanguageRule(unittest.TestCase):
    def test_cjk_is_flagged(self):
        self.assertIn("language", rules(s.check_language("หูฟังรุ่นนี้音质很好", [HEADPHONE])))

    def test_other_script_is_flagged(self):
        self.assertIn("language", rules(s.check_language("หูฟังดีมาก привет", [HEADPHONE])))

    def test_repeated_chars_and_words(self):
        self.assertIn("language", rules(s.check_language("ดีมากกกกกกกก", [HEADPHONE])))
        self.assertIn("language", rules(s.check_language("ดี ดี ดี ดี", [HEADPHONE])))

    def test_english_outside_product_names(self):
        flags = s.check_language("This headset is really great for daily listening and travel", [HEADPHONE])
        self.assertTrue(any("ภาษาอังกฤษ" in f.detail for f in flags))

    def test_product_names_do_not_count_as_english(self):
        self.assertEqual([], s.check_language("หูฟัง SONY WH-1000XM6 รองรับ Bluetooth 5.3 ใช้งานได้ดี", [HEADPHONE]))

    def test_thai_mark_order(self):
        self.assertTrue(s.thai_mark_errors("ก่ิ"))   # วรรณยุกต์มาก่อนสระบน
        self.assertTrue(s.thai_mark_errors("ก่่"))   # วรรณยุกต์ซ้อน
        self.assertTrue(s.thai_mark_errors(" ่"))    # ไม่ได้ตามหลังพยัญชนะ
        self.assertEqual([], s.thai_mark_errors("ที่นี่ดีมาก น้ำ"))

    def test_odd_characters(self):
        self.assertIn("language", rules(s.check_language("หูฟัง�ดี", [HEADPHONE])))


class LengthRule(unittest.TestCase):
    def test_empty(self):
        self.assertEqual(["length"], rules(s.check_length("  ", "stop")))

    def test_truncated(self):
        self.assertTrue(any("done_reason" in f.detail for f in s.check_length("x" * 100, "length")))

    def test_too_short_and_normal(self):
        self.assertEqual(["length"], rules(s.check_length("สั้น", "stop")))
        self.assertEqual([], s.check_length("ก" * 200, "stop"))

    def test_too_long(self):
        self.assertEqual(["length"], rules(s.check_length("ก" * (s.MAX_LENGTH + 1), "stop")))


class PersonaClaimRule(unittest.TestCase):
    def test_claim_without_ranking_is_flagged(self):
        flags = s.check_persona_claim("รุ่นนี้เหมาะกับคนทำงานออฟฟิศ", ranked=False, persona="OFFICE_WORKER")
        self.assertEqual(["persona_claim"], rules(flags))

    def test_claim_with_ranking_is_allowed(self):
        self.assertEqual([], s.check_persona_claim("เหมาะกับโปรแกรมเมอร์ เพราะ RAM 16GB", ranked=True, persona="PROGRAMMER"))

    def test_generic_suitability_is_not_a_persona_claim(self):
        self.assertEqual([], s.check_persona_claim("เหมาะกับการพกพา", ranked=False, persona=None))


class StabilityRule(unittest.TestCase):
    def test_identical(self):
        self.assertEqual((1.0, 1.0), s.stability(["a", "a", "a"]))

    def test_different(self):
        exact, sim = s.stability(["abc", "abd", "xyz"])
        self.assertEqual(0.0, exact)
        self.assertLess(sim, 1.0)

    def test_single_round_has_no_value(self):
        self.assertEqual((None, None), s.stability(["a"]))


class ParseRule(unittest.TestCase):
    def row(self, **kw):
        base = {"parsed": {"category": None, "priceTier": "NONE", "persona": "NONE", "unsupportedCategory": False},
                "criteria": None, "notice": None, "reason": None, "understood": True, "product_count": 1,
                "llm_called": True}
        base.update(kw)
        return base

    def test_matches(self):
        row = self.row(criteria={"category": "Headphone", "maxPrice": 2000, "minPrice": None, "brand": None})
        self.assertEqual([], s.parse_check({"category": "Headphone", "maxPrice": 2000}, row))

    def test_category_part_of_multi_key(self):
        row = self.row(criteria={"category": "Computer Set,Computer / PC", "maxPrice": 30000})
        self.assertEqual([], s.parse_check({"category": "Computer Set", "maxPrice": 30000}, row))

    def test_mismatch_is_reported(self):
        row = self.row(criteria={"category": "Mouse", "maxPrice": 1000})
        self.assertEqual(2, len(s.parse_check({"category": "Headphone", "maxPrice": 2000}, row)))

    def test_behavior_without_llm(self):
        row = self.row(understood=False, product_count=0, llm_called=False,
                       parsed={"unsupportedCategory": True, "priceTier": "NONE", "persona": "NONE"})
        self.assertEqual([], s.parse_check({"behavior": "unsupported_category"}, row))
        row["llm_called"] = True
        self.assertTrue(s.parse_check({"behavior": "unsupported_category"}, row))

    def test_ranked_and_notice(self):
        row = self.row(criteria={"category": "Notebook", "persona": "OFFICE_WORKER"},
                       reason="หมวด Notebook", notice="ตอนนี้ยังไม่มีเกณฑ์จัดอันดับสำหรับคนทำงานในหมวด Notebook")
        self.assertEqual([], s.parse_check({"persona": "OFFICE_WORKER", "ranked": False, "notice": True}, row))

    def test_notice_contains(self):
        row = self.row(understood=False, product_count=0, llm_called=False,
                       notice="ข้อความนี้มีหลายแบรนด์ (ACER, ASUS) ต้องการให้แนะนำแบรนด์ไหนเป็นหลักครับ")
        expect = {"noSearch": True, "noticeContains": "ข้อความนี้มีหลายแบรนด์ (ACER, ASUS)"}
        self.assertEqual([], s.parse_check(expect, row))
        row["notice"] = None
        self.assertEqual(1, len(s.parse_check(expect, row)))

    def test_conversation_expect_string_is_skipped(self):
        self.assertEqual([], s.parse_check("free text", self.row()))


class ScoreAnswerField(unittest.TestCase):
    def test_scores_raw_and_final_text_separately(self):
        row = {"llm_raw_answer": "รุ่นนี้ไม่ได้ระบุแบรนด์", "narration": "จากข้อมูลที่มี พบสินค้าที่เกี่ยวข้องดังนี้: SONY WH-1000XM6 (SONY, 1,990 บาท)",
               "llm_payload_products": [HEADPHONE], "expect": {}, "criteria": {}, "reason": "", "llm_done_reason": "stop"}
        self.assertIn("leak", rules(s.score_answer(row, BRANDS, "llm_raw_answer")))
        self.assertNotIn("leak", rules(s.score_answer(row, BRANDS, "narration")))


class ScoreAnswer(unittest.TestCase):
    def test_clean_answer_has_no_flags(self):
        row = {"llm_raw_answer": "หูฟัง SONY WH-1000XM6 ราคา 1,990 บาท รองรับ Bluetooth 5.3 แบตอยู่ได้ 30H เหมาะกับการฟังเพลงทั่วไป",
               "llm_payload_products": [HEADPHONE], "expect": {"maxPrice": 2000},
               "criteria": {"maxPrice": 2000}, "reason": "หมวด Headphone", "llm_done_reason": "stop"}
        self.assertEqual([], s.score_answer(row, BRANDS))


if __name__ == "__main__":
    unittest.main()
