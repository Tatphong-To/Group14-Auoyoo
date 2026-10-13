-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway)
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/008_password_reset_code.sql
--
-- เปลี่ยน "ลืมรหัสผ่าน" จากลิงก์ในอีเมล เป็นรหัสยืนยัน 6 หลัก:
--   1) ขอรหัส -> แถวใหม่ (code_hash = HMAC-SHA256 ของรหัส, หมดอายุ 5 นาที, กรอกผิดได้ไม่เกิน 5 ครั้ง)
--   2) รหัสถูก -> used=true และออก reset token ชั่วคราว (เก็บแค่ SHA-256 hash, หมดอายุ 10 นาที, ใช้ครั้งเดียว)
--   3) ตั้งรหัสผ่านใหม่ด้วย reset token นั้น
-- ตาราง password_reset_token (token ลิงก์แบบเก่า เก็บ UUID แบบ plain text อายุ 15 นาที) เลิกใช้แล้ว -> ลบทิ้ง

CREATE TABLE IF NOT EXISTS password_reset_code (
    id                     BIGSERIAL PRIMARY KEY,
    user_id                BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    code_hash              VARCHAR(64) NOT NULL,
    expires_at             TIMESTAMP NOT NULL,
    attempts               INT NOT NULL DEFAULT 0,
    used                   BOOLEAN NOT NULL DEFAULT FALSE,
    reset_token_hash       VARCHAR(64) UNIQUE,
    reset_token_expires_at TIMESTAMP,
    reset_token_used       BOOLEAN NOT NULL DEFAULT FALSE,
    created_at             TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_password_reset_code_user_created ON password_reset_code(user_id, created_at DESC);

DROP TABLE IF EXISTS password_reset_token;
