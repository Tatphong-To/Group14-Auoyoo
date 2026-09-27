-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — ต้องรันก่อนเปิด backend เวอร์ชันนี้
-- (ddl-auto=validate จะไม่ยอม start ถ้ายังไม่มีคอลัมน์ exclude_from_recommend)
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/006_fix_misclassified_products_and_recommend_exclusions.sql
--
-- ต่อจาก 005: สินค้าที่ scraper/processing/classify.py จัดหมวดผิด (ตรวจ 2026-09-28) — แก้แบบเจาะจงตามชื่อสินค้า
-- ไม่ได้รัน classify.py ใหม่ทั้งชุด ทุก statement รันซ้ำได้ (รอบสองไม่มีแถวให้แก้)
--
-- หมายเหตุ: ถ้ารัน scraper/processing/setup_db.py ใหม่ การ "ย้ายหมวด" จะถูกเขียนทับกลับ (upsert ทับคอลัมน์ category)
-- ต้องรันไฟล์นี้ (และ 005) ซ้ำ จนกว่าจะแก้ต้นเหตุใน classify.py
-- ส่วน exclude_from_recommend ไม่ถูก setup_db.py เขียนทับ แต่สินค้าที่ร้านเพิ่มใหม่จะไม่ถูก exclude จนกว่าจะรันไฟล์นี้ซ้ำ

-- สินค้าที่อยู่ในหมวดได้ (หน้าดูสินค้าทั่วไปยังเห็น) แต่ไม่ควรถูก AI แนะนำ เพราะไม่มีหมวดที่เหมาะให้ย้ายไป
ALTER TABLE products ADD COLUMN IF NOT EXISTS exclude_from_recommend BOOLEAN NOT NULL DEFAULT FALSE;

-- ---- Monitor ----

-- ปริ้นเตอร์ 4 ชิ้น (FUJIFILM APEOS, CANON SELPHY) -> Printer
UPDATE products SET category = 'Printer'
WHERE category = 'Monitor' AND product_name LIKE 'PRINTER (%';

-- LED Wall ICONN 6 ชิ้น (จอป้ายโฆษณา 39,590-428,000 บาท) — เป็นจอแสดงผลแต่ไม่ใช่จอคอม "จอพรีเมียม" เคยได้ตัวนี้
UPDATE products SET exclude_from_recommend = TRUE
WHERE category = 'Monitor' AND product_name ILIKE 'LED WALL (%' AND NOT exclude_from_recommend;

-- docking station 1 ชิ้น + แผ่นเสริมความแข็งแรงขาตั้งจอ 1 ชิ้น ("จอประหยัด" เคยได้แผ่นเสริม 400 บาท)
UPDATE products SET exclude_from_recommend = TRUE
WHERE category = 'Monitor' AND product_name ~ '^(DOCKING STATION|REINFORCEMENT PLATE) \(' AND NOT exclude_from_recommend;

-- ---- Notebook (JIB) — ของที่ไม่ใช่ตัวเครื่อง ----
-- เก็บ "NOTEBOOK 2 IN 1 (...)" ไว้ใน Notebook — เป็นโน้ตบุ๊กจริงแบบจอพับ 360 องศา

-- กระเป๋า/ซอง/ที่รองระบายความร้อน/ขาตั้ง/อะแดปเตอร์/docking/ถาดใส่ฮาร์ดดิสก์ -> Accessories
UPDATE products SET category = 'Accessories'
WHERE category = 'Notebook' AND source = 'JIB'
  AND product_name ~ '^(BACKPACK|BAGPACK|BAG|SLEEVE|SLIPCASE|COOLING PAD|PORTABLE STAND|DOCKING STATION|ADEPTER|ADAPTER CHARGER|CADDY DRIVE) \(';

-- ปากกา Surface (ร้าน Advice) — "โน้ตบุ๊คประหยัด" เคยได้ปากกาตัวนี้เป็นอันดับแรก -> Accessories
UPDATE products SET category = 'Accessories'
WHERE category = 'Notebook' AND product_name LIKE 'Microsoft Surface Slim Pen%';

-- แรมโน้ตบุ๊กและฮาร์ดดิสก์ 2.5 นิ้วแยกขาย -> Computer Hardware (หมวดเดียวกับแรม/ดิสก์ของคอมตั้งโต๊ะ)
-- ชื่อมีสองแบบ: "RAM NOTEBOOK (แรมโน้ตบุ๊ค) ..." และ "16GB (16GBx1) DDR4 ... RAM NOTEBOOK (...) ..."
UPDATE products SET category = 'Computer Hardware'
WHERE category = 'Notebook' AND source = 'JIB'
  AND (product_name LIKE 'RAM NOTEBOOK (%'
       OR product_name ~ '^\d+GB \(\d+GBx\d+\) DDR\d.*RAM NOTEBOOK \('
       OR product_name ~ '^\d+ (TB|GB) HDD 2\.5 INCH \(');
