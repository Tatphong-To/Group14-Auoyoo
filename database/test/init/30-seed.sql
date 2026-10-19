-- 30: เลือกโหมดจากไฟล์ /seed/MODE (ไม่ใช้ตัวแปร psql / \getenv / \if — ทุกการตัดสินใจเป็น SQL ที่ error ได้จริง)
--   /seed = โฟลเดอร์ที่ compose mount ตาม AUOYOO_SEED_DIR (seed-empty, seed, หรือ fixtures/*)
--   MODE ไม่มี / อ่านไม่ได้ / ค่าไม่ใช่ seeded|empty, ไม่มีไฟล์ dump, โหมด seeded แต่ไม่มี expected.tsv -> ERROR
DO $init$
DECLARE
  v_mode text;
BEGIN
  v_mode := btrim(pg_read_file('/seed/MODE'), E' \t\r\n');
  IF v_mode IS NULL OR v_mode NOT IN ('seeded', 'empty') THEN
    RAISE EXCEPTION 'AUOYOO_INIT invalid seed mode';
  END IF;
  PERFORM pg_stat_file('/seed/03-seed.sql');
  IF v_mode = 'seeded' THEN
    PERFORM pg_stat_file('/seed/expected.tsv');
  END IF;
  CREATE TABLE public.auoyoo_init_state (
    seed_mode text NOT NULL CHECK (seed_mode IN ('seeded', 'empty'))
  );
  INSERT INTO public.auoyoo_init_state (seed_mode) VALUES (v_mode);
END
$init$;

-- พิสูจน์แล้วด้านบนว่าไฟล์มีอยู่ — โหมด empty ไฟล์นี้มีแค่ comment
\i /seed/03-seed.sql
-- pg_dump ตั้ง search_path เป็นค่าว่าง
RESET search_path;
