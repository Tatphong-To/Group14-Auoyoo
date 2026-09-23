-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway)
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/002_create_favorites.sql
-- ตาราง favorites เก็บ "รายการโปรด" ของผู้ใช้แต่ละคน (ต้องล็อกอิน) — ไม่กระทบตารางเดิม

CREATE TABLE IF NOT EXISTS favorites (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    product_id INTEGER NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    -- กันไลค์ซ้ำ: ผู้ใช้หนึ่งคนไลค์สินค้าหนึ่งชิ้นได้แค่แถวเดียว
    CONSTRAINT uq_favorites_user_product UNIQUE (user_id, product_id)
);

CREATE INDEX IF NOT EXISTS idx_favorites_user_id ON favorites(user_id);
