-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/013_user_activity_compare.sql
--
-- ประวัติการเปรียบเทียบสินค้า (หน้า /recommendations?ids=) ในหน้า /history — เฉพาะผู้ที่ล็อกอิน
--   เก็บเป็น type = SEARCH, source = COMPARE (ไม่ต้องแก้ CHECK ของ type ใน migration 010)
--   query_text   = "เปรียบเทียบ 3 รายการ"
--   product_name = ชื่อสินค้าที่เทียบ คั่นด้วย " / " (ชื่อ ณ ตอนนั้น สินค้าถูกลบทีหลังก็ยังอ่านรู้เรื่อง)
--   compare_ids  = รหัสสินค้าตามลำดับที่เทียบ "12,5,40" — ลิงก์กลับไปหน้าเปรียบเทียบเดิม

ALTER TABLE user_activity ADD COLUMN IF NOT EXISTS compare_ids VARCHAR(100);
