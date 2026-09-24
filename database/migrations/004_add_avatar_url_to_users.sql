-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway)
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/004_add_avatar_url_to_users.sql
-- เพิ่มคอลัมน์ avatar_url ลงตาราง users ที่มีอยู่แล้ว — nullable, ไม่กระทบข้อมูลเดิม

ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_url TEXT;
