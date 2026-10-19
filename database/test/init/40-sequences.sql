-- 40: ตั้ง sequence ตามข้อมูลที่โหลดจริง (ทำหลัง setval ที่อาจติดมากับ dump จึงได้ค่าสุดท้ายแน่นอน)
DO $sequences$
DECLARE
  t text;
  seq text;
  max_id bigint;
BEGIN
  FOREACH t IN ARRAY ARRAY['products', 'category_menu', 'category_group'] LOOP
    seq := pg_get_serial_sequence('public.' || t, 'id');
    IF seq IS NULL THEN
      RAISE EXCEPTION 'AUOYOO_INIT no sequence for public.%.id', t;
    END IF;
    EXECUTE format('SELECT max(id) FROM public.%I', t) INTO max_id;
    PERFORM setval(seq, coalesce(max_id, 1), max_id IS NOT NULL);
  END LOOP;
END
$sequences$;
