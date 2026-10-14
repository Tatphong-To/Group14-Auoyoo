-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/010_user_activity.sql
--
-- ประวัติการค้นหา/เข้าชมของผู้ใช้ที่ล็อกอิน (หน้า /history) — คนที่ไม่ได้ล็อกอินไม่ถูกบันทึกเลย
--   type        SEARCH = ค้นหา, VIEW = เข้าชมหน้าสินค้า
--   source      AI = ช่องค้นหา navbar / แชท AI แนะนำ, CATEGORY = ช่องค้นหาหน้าหมวดหมู่, PRODUCT = หน้ารายละเอียดสินค้า
--   category    products.category ของการค้นหา (หมวดที่ AI แยกได้ หรือหมวดที่เจอมากสุดในผลค้นหา) / ของสินค้าที่เข้าชม
--   price       ราคาที่ใช้วิเคราะห์ "ช่วงราคาที่สนใจ": เข้าชม = ราคาสินค้า ณ ตอนนั้น, ค้นหา = งบที่ระบุ (ไม่ระบุงบ = NULL)
--   product_name เก็บชื่อ ณ ตอนเข้าชมไว้ด้วย สินค้าถูกลบทีหลังประวัติยังอ่านรู้เรื่อง (product_id กลายเป็น NULL)
--   created_at  TIMESTAMPTZ — แบ่งวันตามเวลาไทย (Asia/Bangkok) ตอน query

CREATE TABLE IF NOT EXISTS user_activity (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type          VARCHAR(10) NOT NULL CHECK (type IN ('SEARCH', 'VIEW')),
    source        VARCHAR(20) NOT NULL,
    query_text    VARCHAR(500),
    product_id    INT REFERENCES products(id) ON DELETE SET NULL,
    product_name  TEXT,
    category      TEXT,
    price         NUMERIC(12, 2),
    budget_min    NUMERIC(12, 2),
    budget_max    NUMERIC(12, 2),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_user_activity_user_created ON user_activity(user_id, created_at DESC);
