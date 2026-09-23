-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway)
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/001_create_category_group.sql
-- ไม่แก้ตาราง products เดิม เพื่อไม่กระทบ pipeline scrape ที่มีอยู่

CREATE TABLE IF NOT EXISTS category_group (
    id            BIGSERIAL PRIMARY KEY,
    name          TEXT NOT NULL,
    icon          TEXT,
    parent_id     BIGINT REFERENCES category_group(id),
    category_key  TEXT,
    sort_order    INT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_category_group_parent_id ON category_group(parent_id);

-- Seed ข้อมูลตามผลลัพธ์จริงจาก products.category ณ วันที่เขียน migration นี้
-- (SELECT DISTINCT category, COUNT(*) FROM products GROUP BY category ORDER BY category;)
-- ครอบด้วย IF NOT EXISTS เพื่อให้รันซ้ำได้โดยไม่เพิ่มข้อมูลซ้ำ
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM category_group) THEN
        INSERT INTO category_group (id, name, icon, parent_id, category_key, sort_order) VALUES
            (1, 'อุปกรณ์ทั้งหมด', NULL, NULL, NULL, 1),
            (2, 'คอมพิวเตอร์เซ็ต', NULL, NULL, NULL, 2);

        -- ต้องเลื่อน sequence ก่อน insert แถวถัดไป ไม่งั้น nextval() จะชนกับ id ที่ระบุเองด้านบน
        PERFORM setval(pg_get_serial_sequence('category_group', 'id'), 2);

        INSERT INTO category_group (name, icon, parent_id, category_key, sort_order) VALUES
            ('อุปกรณ์เสริม', NULL, 1, 'Accessories', 1),
            ('ฮาร์ดแวร์คอมพิวเตอร์', NULL, 1, 'Computer Hardware', 2),
            ('หูฟัง', NULL, 1, 'Headphone', 3),
            ('คีย์บอร์ด', NULL, 1, 'Keyboard', 4),
            ('จอมอนิเตอร์', NULL, 1, 'Monitor', 5),
            ('เมาส์', NULL, 1, 'Mouse', 6),
            ('แผ่นรองเมาส์', NULL, 1, 'Mouse Pad', 7),
            ('โน้ตบุ๊ค', NULL, 1, 'Notebook', 8),
            ('ปริ้นเตอร์', NULL, 1, 'Printer', 9),
            ('ลำโพง', NULL, 1, 'Speaker', 10),
            -- "Computer / PC" (3 รายการ) กับ "Computer Set" (156 รายการ) เป็น data quality issue ที่ซ้ำซ้อนกัน
            -- รวมเป็น leaf เดียวกัน query ด้วย category IN ('Computer Set', 'Computer / PC')
            ('คอมพิวเตอร์เซ็ต', NULL, 2, 'Computer Set,Computer / PC', 1);
    END IF;
END $$;
