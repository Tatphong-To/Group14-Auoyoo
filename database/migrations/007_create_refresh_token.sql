-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway)
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/007_create_refresh_token.sql
-- ตาราง refresh_token สำหรับ "Remember me": เก็บเฉพาะ SHA-256 hash ของ token (ตัวจริงอยู่ใน HttpOnly cookie ฝั่ง browser เท่านั้น)
-- remember_me=false = cookie แบบ session (หายเมื่อปิดเบราว์เซอร์), true = cookie อายุยาว 30 วัน

CREATE TABLE IF NOT EXISTS refresh_token (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    remember_me BOOLEAN NOT NULL,
    expires_at  TIMESTAMP NOT NULL,
    revoked     BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_refresh_token_user_id ON refresh_token(user_id);
