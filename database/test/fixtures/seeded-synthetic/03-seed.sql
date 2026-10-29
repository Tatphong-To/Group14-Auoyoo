-- fixture seeded-synthetic: ข้อมูลสังเคราะห์ทั้งหมด (ไม่ใช่ข้อมูลจริง ไม่มีข้อมูลส่วนบุคคล) — พิสูจน์เส้นทาง seeded ที่ผ่าน
-- ค่าเวลาใส่ตรง ๆ ทุกคอลัมน์ (ไม่ใช้ DEFAULT NOW()) เพื่อให้ checksum ตอนสร้าง expected.tsv กับตอน init ตรงกัน
-- จำนวนแถวที่ test ใช้ตรวจแบบอิสระ: category_group 4, category_menu 4, products 5
-- category_group มี Speaker (ชื่อ/key ตาม migrations/001) เพื่อให้ parser รู้จักหมวดลำโพง — ทดสอบการกรองสินค้าที่ถูกยกเว้นผ่านคำถาม (TC-AI-004)

INSERT INTO public.category_group (id, name, icon, parent_id, category_key, sort_order) VALUES
  (1, 'Synthetic root group', NULL, NULL, NULL, 1),
  (2, 'Synthetic mice', 'mouse', 1, 'Mouse', 1),
  (3, 'Synthetic keyboards', 'keyboard', 1, 'Keyboard', 2),
  (4, 'ลำโพง', 'speaker', 1, 'Speaker', 3);

INSERT INTO public.category_menu (id, name, icon, slug, parent_id, category_key, sort_order) VALUES
  (1, 'Synthetic root menu', 'grid_view', NULL, NULL, NULL, 1),
  (2, 'Synthetic mouse menu', 'mouse', 'synthetic-mouse', 1, 'Mouse', 1),
  (3, 'Synthetic keyboard menu', 'keyboard', 'synthetic-keyboard', 1, 'Keyboard', 2),
  (4, 'Synthetic standalone menu', NULL, 'synthetic-standalone', NULL, 'Speaker', 2);

INSERT INTO public.products (id, category, brand, display_brand, product_name, specification, price_min, price_max,
                             url, image, scrape_datetime, source, created_at, updated_at, exclude_from_recommend) VALUES
  (1, 'Mouse', 'SynthBrand', 'SynthBrand', 'Synthetic mouse A', 'DPI 1600', 199.00, 249.50,
   'https://synthetic.invalid/products/1', NULL, '2026-01-01 08:00:00', 'SYNTHETIC', '2026-01-01 08:00:00', '2026-01-01 08:00:00', false),
  (2, 'Mouse', 'Unknown', 'OtherSynth', 'Synthetic mouse B', NULL, NULL, NULL,
   'https://synthetic.invalid/products/2', NULL, '2026-01-02 08:00:00', 'SYNTHETIC', '2026-01-02 08:00:00', '2026-01-02 08:00:00', false),
  (3, 'Keyboard', 'SynthBrand', 'SynthBrand', 'Synthetic keyboard', '', 1290, 1290,
   'https://synthetic.invalid/products/3', 'https://synthetic.invalid/img/3.png', '2026-01-03 08:00:00', 'SYNTHETIC', '2026-01-03 08:00:00', '2026-01-03 09:30:00', false),
  (4, 'Speaker', NULL, NULL, 'Synthetic speaker ทดสอบภาษาไทย', 'ลำโพง 2.0', 590.25, 790.75,
   'https://synthetic.invalid/products/4', NULL, NULL, 'SYNTHETIC', '2026-01-04 08:00:00', '2026-01-04 08:00:00', true),
  (5, 'Monitor', 'SynthBrand', 'SynthBrand', 'Synthetic monitor', '24 inch', 3990, 4590,
   'https://synthetic.invalid/products/5', NULL, '2026-01-05 08:00:00', 'SYNTHETIC', '2026-01-05 08:00:00', '2026-01-05 08:00:00', false);
