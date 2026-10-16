-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/014_products_display_brand.sql
--
-- display_brand = แบรนด์ที่ใช้แสดงและกรอง (เมนูแบรนด์หน้าหมวดหมู่, ?brand=, การ์ด/หน้าสินค้า/หน้าเปรียบเทียบ, AI แนะนำ)
--   แบรนด์ที่ร้านระบุ > แบรนด์ที่หาจากชื่อสินค้า (ร้านใส่ "Unknown" เช่น JIB ทั้งหมด) > "Unknown"
--   คอลัมน์ brand เดิมไม่แก้ (เก็บค่าตามที่ร้านให้มา)
--   ตัวหาแบรนด์อยู่ที่ scraper/processing/brand_resolver.py ที่เดียว:
--     - ข้อมูลเดิม: หลังรันไฟล์นี้ ให้รัน backfill ครั้งเดียว
--         cd scraper && .venv/Scripts/python -m processing.backfill_brands
--     - สินค้าใหม่: setup_db.py คำนวณให้ตอน import เอง
--   ยังไม่ได้ backfill (NULL) backend ใช้ brand เดิมแทน

ALTER TABLE products ADD COLUMN IF NOT EXISTS display_brand TEXT;
CREATE INDEX IF NOT EXISTS idx_products_display_brand ON products(display_brand);
