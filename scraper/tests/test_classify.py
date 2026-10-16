"""
รัน: scraper/.venv/Scripts/python -m unittest discover -s scraper/tests -t scraper
ชื่อ/สเปกตัวอย่างคัดจากสินค้าจริงใน DB ที่เคยถูกจัดหมวดผิด (database/migrations/015) — ไม่เรียกร้านจริง
"""
import unittest

from processing.classify import classify_category


class LeadingTypeWinsTest(unittest.TestCase):
    """ประเภทที่ขึ้นต้นชื่อ (HEADSET / Monitor / NOTEBOOK) ชนะคำอื่นในชื่อ/สเปก"""

    def test_headset_with_speaker_in_spec_is_headphone(self):
        self.assertEqual(classify_category(
            "Headset OKER (OE-2699) Black", "AUX 3.5 mm / Speaker Frequency Response : 20Hz-20kHz / Cable length : 2.1M"),
            "Headphone")
        self.assertEqual(classify_category(
            "HEADSET (หูฟัง) AULA S608 - BLACK", "หูฟังเกมมิ่ง ไฟ RGB ความไวของลำโพง 115 ± 3dB"), "Headphone")
        self.assertEqual(classify_category(
            "WIRELESS HEADSET (หูฟังไร้สาย) REDRAGON H848 PRO (BLACK)", "speaker 40mm"), "Headphone")
        self.assertEqual(classify_category(
            "TRUE WIRELESS HEADPHONES (หูฟังทรูไวร์เลส) EARFUN AIR PRO 4", "dynamic speaker"), "Headphone")

    def test_monitor_with_speakers_mouse_or_keyboard_words_is_monitor(self):
        self.assertEqual(classify_category(
            "Monitor (จอมอนิเตอร์) Lenovo L24-4C 67DDKAC6TH - 23.8 Inch IPS FHD 144Hz",
            "มอนิเตอร์ 23.8\" FHD มาพร้อมลำโพงคู่ 3W พอร์ต HDMI"), "Monitor")
        self.assertEqual(classify_category(
            "Monitor (จอมอนิเตอร์) Asus TUF Gaming VG27AQ5A - 27 Inch IPS 2K 210Hz",
            "DisplayWidget Center ปรับค่าผ่านเมาส์ได้สะดวก"), "Monitor")
        self.assertEqual(classify_category(
            "MONITOR (จอมอนิเตอร์) ASUS VT169HE - 15.6 INCH IPS FHD 60Hz TOUCH",
            "เหมาะกับงานที่ใช้คีย์บอร์ดเสมือนหรือมัลติทัช"), "Monitor")
        self.assertEqual(classify_category(
            "จอมอนิเตอร์ DAHUA DHI-LM30-E330CW (VA 200Hz Curved)",
            "30.0 inch | Panel: VA | Interface: 2x HDMI v2.0, 2x DisplayPort 1.2, Headphone Out"), "Monitor")

    def test_notebook_2_in_1_with_detachable_keyboard_is_notebook(self):
        self.assertEqual(classify_category(
            "NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) MICROSOFT SURFACE PRO 12-INCH - SNAPDRAGON X PLUS 16GB/512GB",
            "Qualcomm Snapdragon X Plus / 16GB LPDDR5x / 512GB SSD"), "Notebook")

    def test_notebook_adapter_is_accessory(self):
        self.assertEqual(classify_category(
            "NOTEBOOK ADAPTER (อะแดปเตอร์สำหรับโน้ตบุ๊ค) INNERGIE C10 LITE 100W LAPTOP POWER ADAPTER",
            "อะแดปเตอร์ USB-C 100 วัตต์ รองรับ หูฟังไร้สาย, โน้ตบุ๊ก"), "Accessories")


class UnchangedRulesTest(unittest.TestCase):
    """กฎเดิมที่ต้องไม่เปลี่ยน (สินค้าชุดไม่ใช่ข้อผิดพลาด จึงไม่ถูกกฎใหม่ย้าย)"""

    CASES = [
        ("MOUSE WIRELESS + MOUSE PAD ANITECH CAT-WMP01 PURPLE", "USB Wireless 2.4 GHz / Mouse 1000 DPI", "Mouse Pad"),
        ("เมาส์และคีย์บอร์ด Anitech Mouse + Keyboard PA815 (TH/EN) Black", "Standard Keyboard", "Keyboard"),
        ("Logitech G102 Gaming Mouse", "", "Mouse"),
        ("JBL Bluetooth Speaker", "", "Speaker"),
        ("Samsung 24 inch Monitor", "", "Monitor"),
        ("ASUS Vivobook 15 Notebook", "", "Notebook"),
        ("LG GRAM Notebook 16Z90S", "", "Notebook"),
        ("BENQ Programming Monitor RD320U", "", "Monitor"),
        ("Notebook Charger 65W", "", "Accessories"),
        ("Microsoft Surface USB-C Travel Charger", "", "Accessories"),
        ("Kingston DDR5 RAM", "", "Computer Hardware"),
        ("Computer Set Intel Core i5", "", "Computer Set"),
        ("Monitor Arm Stand", "", None),
        ("Notebook Sleeve Bag", "", None),
        ("Barcode Scanner", "", None),
    ]

    def test_cases(self):
        for name, spec, expected in self.CASES:
            with self.subTest(name=name):
                self.assertEqual(classify_category(name, spec), expected)


if __name__ == "__main__":
    unittest.main()
