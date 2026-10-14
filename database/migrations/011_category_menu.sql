-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/011_category_menu.sql
--
-- เมนูหมวดหมู่ของหน้า /category (sidebar, URL /category/{slug}, sitemap) แยกจาก category_group
-- category_group ยังใช้กับ AI แนะนำสินค้าเหมือนเดิม (คำค้น/ช่วงราคาต่อหมวด) — จัดกลุ่มเมนูใหม่จึงไม่กระทบ AI
--   category_key  products.category ที่อยู่ในหมวดนี้ คั่นด้วย , (เช่น 'Headphone,Speaker')
--   slug          URL ของหมวด (ภาษาอังกฤษ) ไม่ซ้ำกัน; หมวดแม่ที่ไม่มีหน้าของตัวเอง = NULL
--   icon          ชื่อไอคอน Material Symbols (เส้น)
-- หมวดที่ยังไม่มีสินค้า (เช่น แท็บเล็ต) backend ซ่อนให้เอง และแสดงเองเมื่อมีสินค้า

CREATE TABLE IF NOT EXISTS category_menu (
    id            BIGSERIAL PRIMARY KEY,
    name          TEXT NOT NULL,
    icon          TEXT,
    slug          TEXT UNIQUE,
    parent_id     BIGINT REFERENCES category_menu(id) ON DELETE CASCADE,
    category_key  TEXT,
    sort_order    INT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_category_menu_parent_id ON category_menu(parent_id);

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM category_menu) THEN
        INSERT INTO category_menu (id, name, icon, slug, parent_id, category_key, sort_order) VALUES
            (1, 'อุปกรณ์ทั้งหมด', 'grid_view', NULL, NULL, NULL, 1),
            (2, 'คอมพิวเตอร์เซ็ต', 'desktop_windows', NULL, NULL, NULL, 2),
            (3, 'แท็บเล็ต', 'tablet_android', NULL, NULL, NULL, 3);

        INSERT INTO category_menu (id, name, icon, slug, parent_id, category_key, sort_order) VALUES
            (11, 'โน้ตบุ๊ก', 'laptop_chromebook', 'notebook', 1, 'Notebook', 1),
            (12, 'อุปกรณ์เครื่องเสียง', 'headphones', 'audio', 1, 'Headphone,Speaker', 2),
            (13, 'เครื่องพิมพ์', 'print', 'printer', 1, 'Printer', 3),
            (14, 'อุปกรณ์เสริม', 'cable', 'accessories', 1, 'Accessories', 4),
            (15, 'คีย์บอร์ด & เมาส์', 'keyboard', 'keyboard-mouse', 1, 'Keyboard,Mouse,Mouse Pad', 5),
            (16, 'ฮาร์ดแวร์คอมพิวเตอร์', 'memory', 'computer-hardware', 1, 'Computer Hardware', 6),
            (17, 'จอมอนิเตอร์', 'monitor', 'monitor', 1, 'Monitor', 7),
            (21, 'คอมพิวเตอร์เซ็ต', 'desktop_windows', 'computer-set', 2, 'Computer Set,Computer / PC', 1),
            (31, 'แท็บเล็ต', 'tablet_android', 'tablet', 3, 'Tablet', 1);

        PERFORM setval(pg_get_serial_sequence('category_menu', 'id'), 100);
    END IF;
END $$;
