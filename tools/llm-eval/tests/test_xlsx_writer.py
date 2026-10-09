import sys
import tempfile
import unittest
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from xlsx_writer import write_xlsx  # noqa: E402

NS = {"m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main"}


class XlsxWriter(unittest.TestCase):
    def test_writes_valid_package_with_thai_text_and_validation(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "t.xlsx"
            write_xlsx(path, "review", ["id", "คำตอบ", "ความถูกต้อง 1-5"],
                       [["R001", "หูฟัง <ดี> & \"ถูก\"\nบรรทัดสอง", ""], ["R002", "ข้อความ\x01ควบคุม", 3]],
                       validations={2: ["1", "2", "3", "4", "5"]})
            with zipfile.ZipFile(path) as z:
                self.assertIn("xl/worksheets/sheet1.xml", z.namelist())
                for name in z.namelist():
                    ET.fromstring(z.read(name))  # ทุก part ต้องเป็น XML ที่ parse ได้
                sheet = ET.fromstring(z.read("xl/worksheets/sheet1.xml"))
            texts = [t.text for t in sheet.iter("{%s}t" % NS["m"])]
            self.assertIn("หูฟัง <ดี> & \"ถูก\"\nบรรทัดสอง", texts)
            self.assertIn("ข้อความควบคุม", texts)
            dv = sheet.find("m:dataValidations/m:dataValidation", NS)
            self.assertEqual("C2:C3", dv.get("sqref"))


if __name__ == "__main__":
    unittest.main()
