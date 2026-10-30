-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง ไม่แตะข้อมูลเดิม
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/017_google_sign_in.sql
-- ต้องรันก่อน deploy backend เวอร์ชันที่มีเข้าสู่ระบบด้วย Google (ddl-auto=validate: ไม่มีคอลัมน์ google_sub = backend ไม่ start)
--
-- เข้าสู่ระบบด้วย Google:
-- 1) users.google_sub  = "sub" ของบัญชี Google ที่ผูกไว้ (ไม่ซ้ำกัน, null = ยังไม่ผูก)
-- 2) users.password     เป็น null ได้ = บัญชีที่สมัครด้วย Google และยังไม่ได้ตั้งรหัสผ่าน
--                        (บัญชีเดิมทุกบัญชีมีรหัสผ่านอยู่แล้ว — แค่ปลด NOT NULL ข้อมูลไม่เปลี่ยน)

ALTER TABLE users ADD COLUMN IF NOT EXISTS google_sub VARCHAR(255);
CREATE UNIQUE INDEX IF NOT EXISTS uq_users_google_sub ON users(google_sub);

ALTER TABLE users ALTER COLUMN password DROP NOT NULL;
