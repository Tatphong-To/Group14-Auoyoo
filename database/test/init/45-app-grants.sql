-- 45: สิทธิ์ของ auoyoo_test — เฉพาะ DML ที่แอปและเทสต์ใช้ (ไม่มี DDL / TRUNCATE และไม่เป็นเจ้าของตารางใด)
--   ทำหลังสร้างตาราง (01), โหลด seed (30) และตั้ง sequence (40) แล้ว — ก่อน marker (90) ซึ่งเป็นจุดที่ healthcheck ผ่าน
\connect auoyoo_test
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT CONNECT ON DATABASE auoyoo_test TO auoyoo_test;
GRANT USAGE ON SCHEMA public TO auoyoo_test;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO auoyoo_test;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO auoyoo_test;
-- ตารางสถานะของ init ไม่ใช่ข้อมูลของแอป
REVOKE ALL ON public.auoyoo_init_state FROM auoyoo_test;

-- ยืนยันก่อนถึง marker: ไม่ผ่าน = init ล้ม = ไม่มี marker = guard L3 ปฏิเสธทุก connection
DO $app_role$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles
                 WHERE rolname = 'auoyoo_test' AND rolcanlogin
                   AND NOT rolsuper AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls) THEN
    RAISE EXCEPTION 'AUOYOO_INIT app role must be a non-privileged login role';
  END IF;
  IF current_user = 'auoyoo_test' THEN
    RAISE EXCEPTION 'AUOYOO_INIT init must run as the admin role, not the app role';
  END IF;
  IF EXISTS (SELECT 1 FROM pg_tables WHERE schemaname = 'public' AND tableowner = 'auoyoo_test')
     OR EXISTS (SELECT 1 FROM pg_database WHERE datname = 'auoyoo_test' AND pg_get_userbyid(datdba) = 'auoyoo_test') THEN
    RAISE EXCEPTION 'AUOYOO_INIT app role must not own the database or tables';
  END IF;
END
$app_role$;
