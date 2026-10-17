"""
setup_db.py
===========
สคริปต์เดียวจบ: ตั้งค่า .env -> สร้าง database (ถ้ายังไม่มี) ->
สร้างตาราง products -> import ข้อมูลจาก all_products_cleaned.xlsx

วิธีรัน:
    py setup_db.py

ครั้งแรกจะถามค่า DB connection แล้วบันทึกลง .env ให้อัตโนมัติ
รันซ้ำได้เรื่อยๆ ปลอดภัย (ตารางไม่ถูกสร้างซ้ำ, ข้อมูลจะ upsert ตาม url)
"""

import math
import os
import getpass
from pathlib import Path

import pandas as pd
import psycopg2
from psycopg2.extras import execute_values
from dotenv import load_dotenv

try:  # รันแบบ py setup_db.py ในโฟลเดอร์ processing
    from brand_resolver import display_brand
except ImportError:  # รันแบบ module (python -m processing.setup_db)
    from processing.brand_resolver import display_brand


# =========================================================
# PATHS
# =========================================================

BASE_DIR = Path(__file__).resolve().parent.parent  # scraper/
ENV_PATH = BASE_DIR.parent / ".env"  # ขึ้นไป root ของ IT_Project
CLEANED_FILE = BASE_DIR / "data" / "cleaned" / "all_products_cleaned.xlsx"


# =========================================================
# 1) เตรียม .env (ถามค่าเฉพาะถ้ายังไม่มีไฟล์)
# =========================================================

def ensure_env_file():
    if ENV_PATH.exists():
        print(f"พบไฟล์ .env อยู่แล้วที่ {ENV_PATH} (ใช้ค่าที่มีอยู่)")
        return

    print("ยังไม่พบไฟล์ .env -> กรอกค่าเชื่อมต่อ PostgreSQL")
    print("(กด Enter เพื่อใช้ค่า default ในวงเล็บ)\n")

    host = input("DB_HOST [localhost]: ").strip() or "localhost"
    port = input("DB_PORT [5432]: ").strip() or "5432"
    name = input("DB_NAME [it_project_db]: ").strip() or "it_project_db"
    user = input("DB_USER [postgres]: ").strip() or "postgres"
    password = getpass.getpass("DB_PASSWORD: ").strip()

    content = (
        f"DB_HOST={host}\n"
        f"DB_PORT={port}\n"
        f"DB_NAME={name}\n"
        f"DB_USER={user}\n"
        f"DB_PASSWORD={password}\n"
    )

    ENV_PATH.write_text(content, encoding="utf-8")
    print(f"\nบันทึก .env ไว้ที่ {ENV_PATH} เรียบร้อย ✅\n")


# =========================================================
# 2) สร้าง database ถ้ายังไม่มี
# =========================================================

def ensure_database(host, port, user, password, dbname):
    # ต่อเข้า database default 'postgres' ก่อน เพื่อเช็ค/สร้าง database เป้าหมาย
    conn = psycopg2.connect(
        host=host, port=port, user=user, password=password, dbname="postgres"
    )
    conn.autocommit = True
    cur = conn.cursor()

    cur.execute("SELECT 1 FROM pg_database WHERE datname = %s", (dbname,))
    exists = cur.fetchone()

    if exists:
        print(f"Database '{dbname}' มีอยู่แล้ว")
    else:
        cur.execute(f'CREATE DATABASE "{dbname}"')
        print(f"สร้าง Database '{dbname}' สำเร็จ ✅")

    cur.close()
    conn.close()


# =========================================================
# 3) สร้างตาราง products
# =========================================================

CREATE_TABLE_SQL = """
CREATE TABLE IF NOT EXISTS products (
    id                SERIAL PRIMARY KEY,
    category          TEXT NOT NULL,
    brand             TEXT,
    -- แบรนด์ที่ใช้แสดง/กรอง (migration 014) — คำนวณจาก brand + ชื่อสินค้าตอน import (brand_resolver.py)
    display_brand     TEXT,
    product_name      TEXT NOT NULL,
    specification     TEXT,
    price_min         NUMERIC,
    price_max         NUMERIC,
    url               TEXT UNIQUE NOT NULL,
    image             TEXT,
    scrape_datetime   TIMESTAMP,
    source            TEXT,
    created_at        TIMESTAMP DEFAULT NOW(),
    updated_at        TIMESTAMP DEFAULT NOW(),
    -- ตั้งค่าด้วย database/migrations/006 (ไม่ถูก upsert ข้างล่างเขียนทับ)
    exclude_from_recommend BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_products_category ON products(category);
CREATE INDEX IF NOT EXISTS idx_products_brand    ON products(brand);
-- ตารางเดิมที่สร้างก่อน migration 014 (CREATE TABLE IF NOT EXISTS ไม่เพิ่มคอลัมน์ให้)
ALTER TABLE products ADD COLUMN IF NOT EXISTS display_brand TEXT;
CREATE INDEX IF NOT EXISTS idx_products_display_brand ON products(display_brand);
CREATE INDEX IF NOT EXISTS idx_products_source   ON products(source);
"""


def ensure_table(host, port, user, password, dbname):
    conn = psycopg2.connect(
        host=host, port=port, user=user, password=password, dbname=dbname
    )
    cur = conn.cursor()
    cur.execute(CREATE_TABLE_SQL)
    conn.commit()
    cur.close()
    conn.close()
    print("สร้างตาราง 'products' (หรือมีอยู่แล้ว) เรียบร้อย ✅")


# =========================================================
# 4) โหลด Excel
# =========================================================

def load_dataframe():
    if not CLEANED_FILE.exists():
        raise FileNotFoundError(f"ไม่พบไฟล์: {CLEANED_FILE}")

    print(f"กำลังอ่านไฟล์: {CLEANED_FILE}")
    df = pd.read_excel(CLEANED_FILE)

    columns_map = {
        "Category": "category",
        "Brand": "brand",
        "Product Name": "product_name",
        "Specification": "specification",
        "Price_min": "price_min",
        "Price_max": "price_max",
        "URL": "url",
        "Image": "image",
        "Scrape DateTime": "scrape_datetime",
        "Source": "source",
    }

    missing = [c for c in columns_map if c not in df.columns]
    if missing:
        raise ValueError(f"ไฟล์ Excel ขาดคอลัมน์: {missing}")

    df = df[list(columns_map.keys())].rename(columns=columns_map)
    # แบรนด์ที่ใช้แสดง/กรอง: ร้านไม่ระบุ ("Unknown") -> หาจากชื่อสินค้า
    df["display_brand"] = [display_brand(None if pd.isna(b) else b, None if pd.isna(n) else n)
                           for b, n in zip(df["brand"], df["product_name"])]

    before = len(df)
    df = df[df["url"].notna() & (df["url"].astype(str).str.strip() != "")]
    dropped = before - len(df)
    if dropped:
        print(f"⚠ ตัดแถวที่ไม่มี URL ออก: {dropped} แถว")

    # ค่าว่าง (NaN/NaT) แปลงเป็น None ตอนสร้าง record ใน upsert_products() ไม่ใช่ที่นี่
    return df


def to_db_value(value):
    """NaN/NaT/None -> None (= NULL)
    ห้ามพึ่ง df.replace({np.nan: None}) แล้ววน df.iterrows(): iterrows สร้าง Series ใหม่ต่อแถวและแปลง None
    กลับเป็น float('nan') ทำให้ psycopg2 เขียน 'NaN'::numeric ลง price_min/price_max (เคยเกิดกับสินค้า 83 ชิ้น
    ที่ JIB แสดงราคา "N/A" — Java อ่าน NaN เป็น BigDecimal ไม่ได้ หน้าไหนมีสินค้านี้ backend ตอบ 500)
    """
    return None if pd.isna(value) else value


# =========================================================
# 5) Upsert เข้า PostgreSQL
# =========================================================

def upsert_products(host, port, user, password, dbname, df):
    conn = psycopg2.connect(
        host=host, port=port, user=user, password=password, dbname=dbname
    )
    cur = conn.cursor()

    columns = [
        "category", "brand", "display_brand", "product_name", "specification",
        "price_min", "price_max", "url", "image",
        "scrape_datetime", "source",
    ]

    records = [tuple(to_db_value(v) for v in row)
               for row in df[columns].itertuples(index=False, name=None)]
    leftover_nan = sum(1 for r in records for v in r if isinstance(v, float) and math.isnan(v))
    if leftover_nan:
        raise ValueError(f"ยังมีค่า NaN หลุดไป {leftover_nan} ช่อง — ไม่ import เพื่อกันข้อมูลเสีย")

    insert_sql = f"""
        INSERT INTO products ({", ".join(columns)})
        VALUES %s
        ON CONFLICT (url) DO UPDATE SET
            category        = EXCLUDED.category,
            brand           = EXCLUDED.brand,
            display_brand   = EXCLUDED.display_brand,
            product_name    = EXCLUDED.product_name,
            specification   = EXCLUDED.specification,
            price_min       = EXCLUDED.price_min,
            price_max       = EXCLUDED.price_max,
            image           = EXCLUDED.image,
            scrape_datetime = EXCLUDED.scrape_datetime,
            source          = EXCLUDED.source,
            updated_at      = NOW();
    """

    print(f"กำลัง upsert {len(records)} แถวเข้า PostgreSQL ...")
    execute_values(cur, insert_sql, records, page_size=500)

    conn.commit()
    cur.close()
    conn.close()
    print("Import ข้อมูลเสร็จสิ้น ✅")


# =========================================================
# 6) ตรวจสอบผลลัพธ์หลัง import
# =========================================================

def verify(host, port, user, password, dbname):
    conn = psycopg2.connect(
        host=host, port=port, user=user, password=password, dbname=dbname
    )
    cur = conn.cursor()
    cur.execute("SELECT COUNT(*) FROM products;")
    total = cur.fetchone()[0]
    cur.execute("SELECT category, COUNT(*) FROM products GROUP BY category ORDER BY 2 DESC;")
    by_category = cur.fetchall()
    cur.close()
    conn.close()

    print("\n" + "=" * 60)
    print("สรุปข้อมูลในตาราง products")
    print("=" * 60)
    print(f"จำนวนแถวทั้งหมด: {total}")
    for cat, count in by_category:
        print(f"  {cat:<20} {count}")


# =========================================================
# MAIN
# =========================================================

def main():
    ensure_env_file()
    load_dotenv(ENV_PATH)

    host = os.getenv("DB_HOST")
    port = os.getenv("DB_PORT")
    dbname = os.getenv("DB_NAME")
    user = os.getenv("DB_USER")
    password = os.getenv("DB_PASSWORD")

    print("\n[1/4] เช็ค/สร้าง Database ...")
    ensure_database(host, port, user, password, dbname)

    print("\n[2/4] เช็ค/สร้างตาราง products ...")
    ensure_table(host, port, user, password, dbname)

    print("\n[3/4] โหลดข้อมูลจาก Excel ...")
    df = load_dataframe()
    print(f"จำนวนแถวที่จะ import: {len(df)}")

    print("\n[4/4] Import ข้อมูลเข้า Database ...")
    upsert_products(host, port, user, password, dbname, df)

    verify(host, port, user, password, dbname)

    print("\nเสร็จสิ้นทั้งหมด ")


if __name__ == "__main__":
    main()