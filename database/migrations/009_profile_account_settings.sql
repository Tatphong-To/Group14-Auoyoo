-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/009_profile_account_settings.sql
--
-- หน้าโปรไฟล์ใหม่ (แก้ username / อีเมล / เปลี่ยนรหัสผ่าน / รูปบน Cloudinary):
-- 1) password_reset_code -> verification_code ใช้ร่วมทุกงานที่ต้องยืนยันด้วยรหัส 6 หลัก แยกด้วย purpose
--    (PASSWORD_RESET = ลืมรหัสผ่าน, PASSWORD_CHANGE = เปลี่ยนรหัสผ่าน, EMAIL_CHANGE = เปลี่ยนอีเมล)
--    รหัสของงานหนึ่งใช้กับอีกงานไม่ได้ (ตรวจ purpose ทุกครั้ง); target_email = อีเมลใหม่ของงาน EMAIL_CHANGE
-- 2) users.avatar_public_id   = public_id ของรูปบน Cloudinary (ไว้ลบรูปเก่าตอนเปลี่ยนรูป)
-- 3) users.credentials_changed_at = เวลาเปลี่ยนรหัสผ่านล่าสุด — access token ที่ออกก่อนเวลานี้ใช้ไม่ได้ทันที (เครื่องอื่นหลุด)

DO $$
BEGIN
    IF to_regclass('public.password_reset_code') IS NOT NULL AND to_regclass('public.verification_code') IS NULL THEN
        ALTER TABLE password_reset_code RENAME TO verification_code;
    END IF;
    IF to_regclass('public.idx_password_reset_code_user_created') IS NOT NULL THEN
        ALTER INDEX idx_password_reset_code_user_created RENAME TO idx_verification_code_user_created;
    END IF;
END $$;

ALTER TABLE verification_code ADD COLUMN IF NOT EXISTS purpose VARCHAR(30) NOT NULL DEFAULT 'PASSWORD_RESET';
ALTER TABLE verification_code ADD COLUMN IF NOT EXISTS target_email VARCHAR(100);
CREATE INDEX IF NOT EXISTS idx_verification_code_user_purpose ON verification_code(user_id, purpose, created_at DESC);

ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_public_id VARCHAR(255);
ALTER TABLE users ADD COLUMN IF NOT EXISTS credentials_changed_at TIMESTAMP;
