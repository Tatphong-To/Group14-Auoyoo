-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway)
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/003_create_password_reset_token.sql
-- ตาราง password_reset_token เก็บ token สุ่ม (UUID) สำหรับ flow "ลืมรหัสผ่าน" — ไม่ใช่ JWT,
-- ใช้ได้ครั้งเดียว (used=true หลังใช้) และหมดอายุ 15 นาที ไม่กระทบตารางเดิม

CREATE TABLE IF NOT EXISTS password_reset_token (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token      VARCHAR(255) NOT NULL UNIQUE,
    expires_at TIMESTAMP NOT NULL,
    used       BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_password_reset_token_token ON password_reset_token(token);
CREATE INDEX IF NOT EXISTS idx_password_reset_token_user_id ON password_reset_token(user_id);
