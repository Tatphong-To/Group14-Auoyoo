-- fixture: ข้อมูลสังเคราะห์ (ไม่ใช่ข้อมูลจริง) สำหรับพิสูจน์ว่า 50-verify ปฏิเสธ expected.tsv ที่ไม่ตรง
INSERT INTO public.category_group (id, name, icon, parent_id, category_key, sort_order)
VALUES (1, 'fixture group', NULL, NULL, 'Mouse', 1);
INSERT INTO public.category_menu (id, name, icon, slug, parent_id, category_key, sort_order)
VALUES (1, 'fixture menu', NULL, 'fixture', NULL, 'Mouse', 1);
INSERT INTO public.products (id, category, brand, display_brand, product_name, specification, price_min, price_max,
                             url, image, scrape_datetime, source, exclude_from_recommend)
VALUES (1, 'Mouse', 'Fixture', 'Fixture', 'Fixture mouse', NULL, 100, 100,
        'https://fixture.invalid/p/1', NULL, '2026-01-01 00:00:00', 'FIXTURE', false);
