"""
backfill_brands.py
==================
เติม products.display_brand ให้สินค้าที่มีอยู่แล้วในตาราง (ครั้งเดียว หลังรัน database/migrations/014)
สินค้าที่ import ใหม่ setup_db.py คำนวณให้เอง — รันซ้ำได้ อัปเดตเฉพาะแถวที่ค่าเปลี่ยน, คอลัมน์ brand เดิมไม่แก้

วิธีรัน (ในโฟลเดอร์ scraper/processing):
    py backfill_brands.py            อัปเดตจริง
    py backfill_brands.py --dry-run  นับอย่างเดียว ไม่เขียน
"""
import os
import sys
from pathlib import Path

import psycopg2
from psycopg2.extras import execute_values
from dotenv import load_dotenv

try:
    from brand_resolver import UNKNOWN, display_brand
except ImportError:
    from processing.brand_resolver import UNKNOWN, display_brand

ENV_PATH = Path(__file__).resolve().parent.parent.parent / ".env"


def main():
    dry_run = "--dry-run" in sys.argv
    load_dotenv(ENV_PATH)
    conn = psycopg2.connect(host=os.getenv("DB_HOST"), port=os.getenv("DB_PORT"), user=os.getenv("DB_USER"),
                            password=os.getenv("DB_PASSWORD"), dbname=os.getenv("DB_NAME"))
    cur = conn.cursor()
    cur.execute("SELECT id, brand, product_name, display_brand FROM products")
    rows = cur.fetchall()
    changes = [(display_brand(brand, name), pid) for pid, brand, name, current in rows
               if display_brand(brand, name) != current]
    found = sum(1 for pid, brand, name, _ in rows
                if (brand is None or brand.strip().lower() in ("", "unknown")) and display_brand(brand, name) != UNKNOWN)
    unknown_left = sum(1 for _, brand, name, _ in rows if display_brand(brand, name) == UNKNOWN)
    print(f"สินค้าทั้งหมด {len(rows)} | หาแบรนด์จากชื่อเจอ {found} | ยังไม่ระบุแบรนด์ {unknown_left} | ต้องอัปเดต {len(changes)} แถว")
    if dry_run or not changes:
        conn.close()
        return
    execute_values(cur, "UPDATE products AS p SET display_brand = v.display_brand FROM (VALUES %s) AS v(display_brand, id) "
                        "WHERE p.id = v.id", changes, page_size=1000)
    conn.commit()
    cur.close()
    conn.close()
    print("อัปเดต display_brand เสร็จ ✅")


if __name__ == "__main__":
    main()
