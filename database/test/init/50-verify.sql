-- 50: ตรวจความครบของข้อมูลหลัง seed — ไม่ผ่าน = RAISE (init หยุด -> ไม่มี marker)
-- checksum: md5 ของ to_jsonb(แถว) เรียงตาม id
--   to_jsonb ใส่ทุกคอลัมน์ (ไม่ขึ้นกับลำดับคอลัมน์จริง), แยก NULL กับ '' ได้, เวลาเป็น ISO เสมอ (ไม่ขึ้นกับ DateStyle)
--   ตารางว่าง -> string_agg = NULL -> แทนด้วย '<EMPTY>' แล้วเทียบด้วย IS DISTINCT FROM (ไม่มีทางผ่านเพราะ NULL)
-- column_signature: ชื่อ + ชนิด + precision/scale/length + nullable เรียงตามชื่อ (ต้องเท่ากันทุกตัวกับ DB ต้นทาง)

-- BEGIN auoyoo_seed_checksums (Phase 2C ใช้ SELECT เดียวกันนี้กับ DB พัฒนาแบบอ่านอย่างเดียวเพื่อสร้าง expected.tsv)
CREATE VIEW public.auoyoo_seed_checksums AS
WITH sig AS (
  SELECT c.table_name::text AS table_name,
         string_agg(concat_ws(':', c.column_name, c.data_type,
                              coalesce(c.numeric_precision::text, '-'), coalesce(c.numeric_scale::text, '-'),
                              coalesce(c.character_maximum_length::text, '-'), c.is_nullable),
                    '|' ORDER BY c.column_name) AS column_signature
  FROM information_schema.columns c
  WHERE c.table_schema = 'public' AND c.table_name IN ('products', 'category_menu', 'category_group')
  GROUP BY c.table_name
), data AS (
  SELECT 'products'::text AS table_name, count(*) AS row_count,
         md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY t.id)) AS checksum
  FROM public.products t
  UNION ALL
  SELECT 'category_menu', count(*), md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY t.id)) FROM public.category_menu t
  UNION ALL
  SELECT 'category_group', count(*), md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY t.id)) FROM public.category_group t
)
SELECT d.table_name, d.row_count,
       coalesce(d.checksum, '<EMPTY>') AS checksum,
       coalesce(s.column_signature, '<NO-COLUMNS>') AS column_signature
FROM data d
LEFT JOIN sig s ON s.table_name = d.table_name;
-- END auoyoo_seed_checksums

DO $verify$
DECLARE
  v_mode text;
  n bigint;
  mismatched text;
  t text;
  seq text;
  max_id bigint;
  v_last bigint;
  v_called boolean;
BEGIN
  SELECT count(*) INTO n FROM public.auoyoo_init_state;
  IF n IS DISTINCT FROM 1 THEN
    RAISE EXCEPTION 'AUOYOO_INIT auoyoo_init_state must have exactly 1 row (found %)', n;
  END IF;
  SELECT s.seed_mode INTO STRICT v_mode FROM public.auoyoo_init_state s;

  -- seed ห้ามมีข้อมูลผู้ใช้ / token / รหัสยืนยัน
  IF EXISTS (SELECT 1 FROM public.users)
     OR EXISTS (SELECT 1 FROM public.favorites)
     OR EXISTS (SELECT 1 FROM public.user_activity)
     OR EXISTS (SELECT 1 FROM public.verification_code)
     OR EXISTS (SELECT 1 FROM public.refresh_token) THEN
    RAISE EXCEPTION 'AUOYOO_INIT user tables must be empty after seed';
  END IF;

  -- FK ถูกปิดด้วย --disable-triggers ระหว่าง restore -> ตรวจ parent_id เอง
  SELECT count(*) INTO n FROM public.category_menu c
  WHERE c.parent_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.category_menu p WHERE p.id = c.parent_id);
  IF n <> 0 THEN
    RAISE EXCEPTION 'AUOYOO_INIT category_menu has % orphan parent_id', n;
  END IF;
  SELECT count(*) INTO n FROM public.category_group c
  WHERE c.parent_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.category_group p WHERE p.id = c.parent_id);
  IF n <> 0 THEN
    RAISE EXCEPTION 'AUOYOO_INIT category_group has % orphan parent_id', n;
  END IF;

  -- sequence ต้องไม่ต่ำกว่า max(id)
  FOREACH t IN ARRAY ARRAY['products', 'category_menu', 'category_group'] LOOP
    seq := pg_get_serial_sequence('public.' || t, 'id');
    IF seq IS NULL THEN
      RAISE EXCEPTION 'AUOYOO_INIT no sequence for public.%.id', t;
    END IF;
    EXECUTE format('SELECT max(id) FROM public.%I', t) INTO max_id;
    EXECUTE format('SELECT last_value, is_called FROM %s', seq) INTO v_last, v_called;
    IF max_id IS NOT NULL AND (v_last < max_id OR NOT v_called) THEN
      RAISE EXCEPTION 'AUOYOO_INIT sequence of public.% is behind max(id)', t;
    END IF;
  END LOOP;

  IF v_mode = 'empty' THEN
    IF EXISTS (SELECT 1 FROM public.auoyoo_seed_checksums WHERE row_count <> 0) THEN
      RAISE EXCEPTION 'AUOYOO_INIT empty mode but seed tables are not empty';
    END IF;
  ELSIF v_mode = 'seeded' THEN
    CREATE TEMP TABLE auoyoo_expected (
      table_name text NOT NULL,
      row_count bigint NOT NULL,
      checksum text NOT NULL,
      column_signature text NOT NULL
    );
    EXECUTE 'COPY auoyoo_expected FROM ''/seed/expected.tsv''';

    SELECT count(*) INTO n FROM auoyoo_expected;
    IF n <> 3 OR (SELECT count(DISTINCT e.table_name) FROM auoyoo_expected e) <> 3 THEN
      RAISE EXCEPTION 'AUOYOO_INIT expected.tsv must have exactly 3 distinct rows (found %)', n;
    END IF;

    SELECT string_agg(coalesce(a.table_name, e.table_name), ', ') INTO mismatched
    FROM public.auoyoo_seed_checksums a
    FULL JOIN auoyoo_expected e ON e.table_name = a.table_name
    WHERE a.table_name IS NULL OR e.table_name IS NULL
       OR a.row_count IS DISTINCT FROM e.row_count
       OR a.checksum IS DISTINCT FROM e.checksum
       OR a.column_signature IS DISTINCT FROM e.column_signature;
    IF mismatched IS NOT NULL THEN
      RAISE EXCEPTION 'AUOYOO_INIT seed does not match expected.tsv: %', mismatched;
    END IF;

    IF EXISTS (SELECT 1 FROM public.auoyoo_seed_checksums WHERE row_count = 0 OR checksum = '<EMPTY>') THEN
      RAISE EXCEPTION 'AUOYOO_INIT seeded mode requires all seed tables to be non-empty';
    END IF;
  ELSE
    RAISE EXCEPTION 'AUOYOO_INIT unknown seed mode';
  END IF;
END
$verify$;
