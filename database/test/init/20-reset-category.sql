-- 20: ล้างข้อมูลเริ่มต้นของ category_* ที่ schema.sql ใส่ไว้ (ไม่งั้น seed จาก DB พัฒนาชน primary key)
-- ไม่มี CASCADE: ถ้ามีตารางอื่นอ้างถึง PostgreSQL จะ error เอง (10-precheck ยืนยันไว้แล้วว่ามีแค่ self-FK)
-- ทำใน test DB ตอน init เท่านั้น
TRUNCATE TABLE public.category_menu, public.category_group RESTART IDENTITY;
