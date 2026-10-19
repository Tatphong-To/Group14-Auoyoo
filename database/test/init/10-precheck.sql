-- 10: ตรวจก่อนล้าง/โหลดข้อมูล — ไม่ผ่าน = RAISE (SQL error -> init หยุด -> ไม่มี marker)
--   FK ที่ชี้มาที่ตาราง seed ต้องมีแค่ self-FK ของ category_* และ favorites/user_activity -> products
--   (ถ้ามีตารางอื่นชี้มา TRUNCATE ใน 20 แบบไม่มี CASCADE จะไม่ปลอดภัย จึงหยุดตรงนี้ก่อน)
DO $precheck$
DECLARE
  unexpected text;
BEGIN
  SELECT string_agg(format('%s.%s -> %s', c.conrelid::regclass, c.conname, c.confrelid::regclass), ', ')
    INTO unexpected
  FROM pg_constraint c
  WHERE c.contype = 'f'
    AND c.confrelid IN ('public.products'::regclass, 'public.category_menu'::regclass, 'public.category_group'::regclass)
    AND c.conrelid <> c.confrelid
    AND (c.conrelid, c.confrelid) NOT IN (('public.favorites'::regclass, 'public.products'::regclass),
                                          ('public.user_activity'::regclass, 'public.products'::regclass));
  IF unexpected IS NOT NULL THEN
    RAISE EXCEPTION 'AUOYOO_INIT unexpected foreign keys: %', unexpected;
  END IF;

  IF EXISTS (SELECT 1 FROM public.products)
     OR EXISTS (SELECT 1 FROM public.users)
     OR EXISTS (SELECT 1 FROM public.favorites)
     OR EXISTS (SELECT 1 FROM public.user_activity)
     OR EXISTS (SELECT 1 FROM public.verification_code)
     OR EXISTS (SELECT 1 FROM public.refresh_token) THEN
    RAISE EXCEPTION 'AUOYOO_INIT expected empty tables before seed';
  END IF;
END
$precheck$;
