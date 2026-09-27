-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway)
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/005_move_misclassified_gpus_out_of_monitor.sql
--
-- ย้ายการ์ดจอ (JIB ขึ้นชื่อว่า "VGA (การ์ดแสดงผล) ...") ที่ถูกจัดเป็น Monitor กลับไป Computer Hardware — 75 ชิ้น ตรวจ 2026-09-28
-- สาเหตุ: scraper/processing/classify.py เช็ค MONITOR_KEYWORDS กับ "ชื่อ + สเปก" ก่อนหมวดฮาร์ดแวร์
-- และสเปกการ์ดจอของ JIB มีคำว่า "จอภาพ" (เช่น รองรับการต่อจอภาพ) จึงตกหมวด Monitor
-- (การ์ดจออีก 73 ชิ้นที่สเปกไม่มีคำนั้นอยู่ Computer Hardware ถูกต้องอยู่แล้ว)
--
-- เลือกด้วย prefix ชื่อสินค้าของ JIB ตรง ๆ ไม่ใช้คำว่า "VGA" เฉย ๆ เพราะจอจริงบางรุ่นมีคำนั้นเป็นช่องต่อ
-- เช่น "MONITOR (จอมอนิเตอร์) DELL 23.8 INCH 1920X1080 VGA+DP" ต้องอยู่ Monitor ต่อไป
-- รันซ้ำได้ (รอบสองไม่มีแถวให้แก้แล้ว)
--
-- หมายเหตุ: ถ้ารัน scraper/processing/setup_db.py ใหม่จากไฟล์ cleaned เดิม หมวดจะกลับเป็น Monitor อีก
-- ต้องรันไฟล์นี้ซ้ำ จนกว่าจะแก้ลำดับการเช็คใน classify.py

UPDATE products
SET category = 'Computer Hardware'
WHERE category = 'Monitor'
  AND product_name LIKE 'VGA (การ์ดแสดงผล)%';
