"""
รัน: scraper/.venv/Scripts/python -m unittest discover -s scraper/tests -t scraper
ชื่อสินค้าตัวอย่างตามรูปแบบชื่อของ JIB/Advice ใน DB (ไม่เรียกร้านจริง)
"""
import unittest

from processing.brand_resolver import UNKNOWN, display_brand, from_name


class FromNameTest(unittest.TestCase):

    CASES = [
        ("VGA (การ์ดแสดงผล) GALAX GEFORCE RTX 5060 1-CLICK OC V2 - 8GB GDDR7", "GALAX"),
        ("VGA (การ์ดแสดงผล) LEADTEK NVIDIA RTX A400 4GB GDDR6", "LEADTEK"),
        ("KEYBOARD (คีย์บอร์ด) FANTECH MK894 ATOM96", "FANTECH"),
        ("WIRELESS MOUSE (เมาส์ไร้สาย) RAZER NAGA V3 PRO - BLACK", "RAZER"),
        ("KEYBOARD (คีย์บอร์ด) KEYCHRON K10 MAX", "KEYCHRON"),
        ("POWER SUPPLY (อุปกรณ์จ่ายไฟ) COOLER MASTER MWE 650 BRONZE", "COOLER MASTER"),
        ("KEYBOARD (คีย์บอร์ด) ROYAL KLUDGE RK61", "ROYAL KLUDGE"),
        ("RAM DDR5(5600) 32GB (16GBX2) KINGSTON FURY BEAST", "KINGSTON"),
        ("16GB DDR5 6000MHz RAM (แรมพีซี) PATRIOT VIPER VENOM DDR5 - AMD EXPO INTEL XMP CL30", "PATRIOT"),
        ("BAG (กระเป๋า) MI CASUAL DAYPACK (ZJB4143GL) BLACK", "XIAOMI"),
        ("MOUSE (เมาส์) NEXT GAMING M1", "NEXT"),
        ("CPU (ซีพียู) AMD RYZEN 5 7500F (SOCKET AM5)", "AMD"),
        ("Smart Card Reader DRAGON DBT-168", "DRAGON"),
        # คำเต็มเท่านั้น: REDRAGON/SNAPDRAGON ไม่ใช่ DRAGON
        ("KEYBOARD (คีย์บอร์ด) REDRAGON K617 FIZZ (WHITE & GREY)", "REDRAGON"),
        ("NOTEBOOK (โน้ตบุ๊ค) MICROSOFT SURFACE LAPTOP 13 - SNAPDRAGON X PLUS 16GB/512GB PLATINUM", "MICROSOFT"),
    ]

    def test_finds_brand_in_name(self):
        for name, brand in self.CASES:
            with self.subTest(name=name):
                self.assertEqual(from_name(name), brand)

    def test_ignores_brands_after_spaced_dash(self):
        # ส่วนหลัง " - " เป็นสเปก/สี: แบรนด์ที่อยู่หลังขีดไม่นับ (ช่องว่างกี่ตัวก็ได้ / tab ก็ได้)
        self.assertIsNone(from_name("SOUND CARD USB VIRTUAL 7.1 - RAZER EDITION"))
        self.assertEqual(from_name("SOUND CARD USB RAZER   -   LOGITECH EDITION"), "RAZER")
        self.assertEqual(from_name("SOUND CARD USB RAZER\t-\tLOGITECH"), "RAZER")
        # ขีดในคำ (ไม่มีช่องว่างรอบ) ไม่ใช่ตัวคั่น
        self.assertEqual(from_name("SOUND CARD USB-C LOGITECH"), "LOGITECH")

    def test_ambiguous_words_only_at_the_start(self):
        self.assertIsNone(from_name("HEADPHONE (หูฟัง) FOO NEXT GEN"))

    def test_store_computer_sets_have_no_brand(self):
        self.assertIsNone(from_name("COMPUTER SET JIB MARU-2608092 RYZEN 7 9800X3D / B650 / 32GB DDR5"))
        self.assertIsNone(from_name("คอมเซ็ต Advice : Computer Set AMD #A291 RYZEN 5 5600"))


class DisplayBrandTest(unittest.TestCase):

    def test_store_brand_wins(self):
        self.assertEqual(display_brand("HP", "Notebook ASUS ..."), "HP")

    def test_unknown_brand_found_from_name(self):
        self.assertEqual(display_brand("Unknown", "VGA (การ์ดแสดงผล) GALAX GEFORCE RTX 5060 - 8GB"), "GALAX")
        self.assertEqual(display_brand(None, "KEYBOARD (คีย์บอร์ด) KEYCHRON K2"), "KEYCHRON")

    def test_not_found_is_unknown(self):
        self.assertEqual(display_brand("Unknown", "SOUND CARD USB VIRTUAL 7.1"), UNKNOWN)
        self.assertEqual(display_brand("", None), UNKNOWN)


if __name__ == "__main__":
    unittest.main()
