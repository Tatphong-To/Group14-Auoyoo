-- 05: role ของแอป/เทสต์แบบสิทธิ์ต่ำ (least privilege)
--   POSTGRES_USER (auoyoo_test_admin) เป็น superuser ที่ใช้เฉพาะตอน init (pg_read_file, COPY, CREATE DATABASE ของ decoy)
--   auoyoo_test = user ที่ backend ใช้ระหว่างเทสต์ (ตรงกับ TestDatabaseGuard.USERNAME และ test config)
--   ไม่ใช่ superuser, สร้าง DB/role ไม่ได้, ไม่ทำ replication, ไม่ bypass RLS — สิทธิ์ตารางให้ใน 45-app-grants.sql
-- รหัสผ่านใช้กับ test container ที่ทิ้งได้เท่านั้น (ตรงกับ backend/src/test/resources/config/application.properties)
CREATE ROLE auoyoo_test LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD 'auoyoo_test_only_pw';
