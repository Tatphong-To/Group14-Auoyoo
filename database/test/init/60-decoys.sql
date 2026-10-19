-- 60: role/DB ล่อ สำหรับพิสูจน์ guard L3 (TestDatabaseIdentityIT) — มีอยู่ใน test container เท่านั้น
--   auoyoo_decoy_user      : user ผิด  -> L3 "wrong user"
--   auoyoo_decoy_nomarker  : DB ที่ไม่มีตาราง marker -> L3 "marker missing"
--   auoyoo_decoy_marked    : DB ผิดชื่อแต่มี marker + token ถูก (seed_mode = empty) -> L3 "wrong database" / "not seeded"
-- รหัสผ่านใช้กับ test container ที่ทิ้งได้เท่านั้น
CREATE ROLE auoyoo_decoy_user LOGIN PASSWORD 'auoyoo_decoy_only_pw';
CREATE DATABASE auoyoo_decoy_nomarker;
CREATE DATABASE auoyoo_decoy_marked;

\connect auoyoo_decoy_marked
CREATE TABLE public.auoyoo_test_marker (
  token text NOT NULL,
  seed_mode text NOT NULL CHECK (seed_mode IN ('seeded', 'empty')),
  created_at timestamptz NOT NULL DEFAULT now()
);
INSERT INTO public.auoyoo_test_marker (token, seed_mode)
VALUES ('auoyoo-test-marker-7f3c9a52e1b84d06a5c2f19e8b3d4a70', 'empty');
GRANT SELECT ON public.auoyoo_test_marker TO PUBLIC;

-- กลับไป DB ทดสอบหลัก (ไม่พึ่งว่า entrypoint เปิด session ใหม่ให้แต่ละไฟล์)
\connect auoyoo_test
