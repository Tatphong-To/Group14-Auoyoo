-- 90: marker ของ test DB — สร้างเป็นขั้นสุดท้ายหลังทุกการตรวจผ่าน (ขั้นไหนล้ม = ไม่มี marker = guard L3 ปฏิเสธทุก connection)
-- token ต้องตรงกับ TestDatabaseGuard.MARKER_TOKEN (GuardSqlTest ตรวจ) — ไม่ใช่ความลับ ใช้ระบุตัวตน
\connect auoyoo_test
DO $marker$
DECLARE
  v_mode text;
BEGIN
  IF current_database() IS DISTINCT FROM 'auoyoo_test' THEN
    RAISE EXCEPTION 'AUOYOO_INIT marker must be created in auoyoo_test';
  END IF;
  SELECT s.seed_mode INTO STRICT v_mode FROM public.auoyoo_init_state s;
  CREATE TABLE public.auoyoo_test_marker (
    token text NOT NULL,
    seed_mode text NOT NULL CHECK (seed_mode IN ('seeded', 'empty')),
    created_at timestamptz NOT NULL DEFAULT now()
  );
  INSERT INTO public.auoyoo_test_marker (token, seed_mode)
  VALUES ('auoyoo-test-marker-7f3c9a52e1b84d06a5c2f19e8b3d4a70', v_mode);
END
$marker$;
GRANT SELECT ON public.auoyoo_test_marker TO PUBLIC;
