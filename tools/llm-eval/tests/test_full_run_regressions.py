"""กรณีจริงจากรอบ full-20261009 ที่ตรวจด้วยมือแล้ว (fixtures/full_run_cases.json)

- fp_* = false positive ของ scorer v1 -> v2 ต้องไม่ flag token นี้ในกฎนี้แล้ว
- tp_* = ของจริง -> ต้องยังถูก flag (กันไม่ให้แก้กฎจนหลวมเกิน)
แต่ละ case เก็บคำตอบดิบเต็ม + สินค้าที่ส่งเข้า LLM จริง + criteria/reason ของแถวนั้น
"""
import json
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))

import scoring  # noqa: E402

CASES = json.loads((HERE / "fixtures" / "full_run_cases.json").read_text(encoding="utf-8"))
BRANDS = ["ACER", "ASUS", "HP", "LENOVO", "LOGITECH", "MICROSOFT", "MSI", "NUBWO", "OKER", "SONY"]


class FullRunRegressions(unittest.TestCase):
    def test_cases(self):
        self.assertEqual(16, len(CASES))
        for case in CASES:
            with self.subTest(case["id"], source=case["source"]):
                flags = scoring.score_answer(case["row"], BRANDS)
                hit = [f.detail for f in flags if f.rule == case["rule"] and case["token"] in f.detail]
                if case["expect_flag"]:
                    self.assertTrue(hit, f'{case["why"]} — ต้องยัง flag แต่ไม่พบ')
                else:
                    self.assertFalse(hit, f'{case["why"]} — false positive ยังอยู่: {hit}')


if __name__ == "__main__":
    unittest.main()
