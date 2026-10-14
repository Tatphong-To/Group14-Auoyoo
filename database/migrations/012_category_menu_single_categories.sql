-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/012_category_menu_single_categories.sql
--
-- เปลี่ยนเมนู "อุปกรณ์ทั้งหมด" ของหน้า /category จากกลุ่มรวม (migration 011) เป็นหมวดเดี่ยวตาม products.category ทีละหมวด
-- (หูฟัง/ลำโพง แยกกัน, คีย์บอร์ด/เมาส์/แผ่นรองเมาส์ แยกกัน) — slug เดี่ยวเช่น /category/headphone, /category/mouse-pad
-- slug กลุ่มเดิม /category/audio และ /category/keyboard-mouse ฝั่ง frontend พาไป headphone / keyboard ให้
-- คอมพิวเตอร์เซ็ต และ แท็บเล็ต (ซ่อนจนกว่าจะมีสินค้า) เหมือนเดิม; category_group ของ AI ไม่แตะ

BEGIN;

DELETE FROM category_menu WHERE parent_id = 1;

INSERT INTO category_menu (id, name, icon, slug, parent_id, category_key, sort_order) VALUES
    (41, 'อุปกรณ์เสริม', 'cable', 'accessories', 1, 'Accessories', 1),
    (42, 'ฮาร์ดแวร์คอมพิวเตอร์', 'memory', 'computer-hardware', 1, 'Computer Hardware', 2),
    (43, 'หูฟัง', 'headphones', 'headphone', 1, 'Headphone', 3),
    (44, 'คีย์บอร์ด', 'keyboard', 'keyboard', 1, 'Keyboard', 4),
    (45, 'จอมอนิเตอร์', 'monitor', 'monitor', 1, 'Monitor', 5),
    (46, 'เมาส์', 'mouse', 'mouse', 1, 'Mouse', 6),
    (47, 'แผ่นรองเมาส์', 'rectangle', 'mouse-pad', 1, 'Mouse Pad', 7),
    (48, 'โน้ตบุ๊ก', 'laptop_chromebook', 'notebook', 1, 'Notebook', 8),
    (49, 'ปริ้นเตอร์', 'print', 'printer', 1, 'Printer', 9),
    (50, 'ลำโพง', 'speaker', 'speaker', 1, 'Speaker', 10);

SELECT setval(pg_get_serial_sequence('category_menu', 'id'), GREATEST(100, (SELECT MAX(id) FROM category_menu)));

COMMIT;
