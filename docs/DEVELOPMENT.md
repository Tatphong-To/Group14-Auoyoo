# คู่มือนักพัฒนา — รันและอัปเดตฐานข้อมูล (Auoyoo)

เว็บแนะนำและเปรียบเทียบสินค้าไอที (ข้อมูลจาก Advice, Banana IT, JIB)

| โฟลเดอร์ | คืออะไร |
|---|---|
| `backend/` | Spring Boot API — วิธีรันดู [backend/README.md](../backend/README.md) |
| `frontend/` | Angular |
| `scraper/` | ดึงข้อมูลจากร้าน + จัดหมวด + import เข้า DB (`scraper/processing/setup_db.py`) |
| `database/` | `schema.sql` (ใช้ตอนสร้าง DB ใหม่) และ `migrations/` (แก้ DB ที่มีอยู่แล้ว) |
| `scripts/run-migrations.ps1` | อัปเดต DB ให้เป็นเวอร์ชันล่าสุดในคำสั่งเดียว |

## อัปเดตฐานข้อมูลหลังดึงโค้ดใหม่ (`git pull`)

ต้องมี: Docker Desktop เปิดอยู่, ไฟล์ `.env` ที่ root ของโปรเจกต์ (มี `DB_USER`, `DB_PASSWORD`, `DB_NAME`, `DB_HOST`, `DB_PORT`)
และ Python 3 ที่ติดตั้ง package ของ scraper แล้ว (`pip install -r scraper/requirements.txt` หรือใช้ `scraper/.venv`)

```powershell
docker compose -f docker-compose.dev.yml up -d db
powershell -ExecutionPolicy Bypass -File scripts/run-migrations.ps1
```

สคริปต์จะ:

1. รัน `database/migrations/*.sql` ทุกไฟล์ตามลำดับชื่อ (`001_...` → `015_...`) ในคอนเทนเนอร์ `itproject_db` — ไม่ต้องติดตั้ง psql
2. จดไฟล์ที่รันสำเร็จไว้ในตาราง `schema_migrations` — รันสคริปต์กี่รอบก็ได้ ตัวที่รันแล้วจะถูกข้าม
3. รัน `scraper/processing/backfill_brands.py` ต่อท้ายถ้ายังไม่เคยรัน (เติมแบรนด์ที่หาจากชื่อสินค้าลง `products.display_brand`)

ตัวอย่างผลลัพธ์:

```text
Migration ทั้งหมด 15 ไฟล์ | รันแล้ว 8 | จะรัน 7
  ✔ 009_profile_account_settings.sql
  ...
  ✔ 015_fix_misclassified_products.sql
  ✔ backfill_brands.py
เสร็จ — DB เป็นเวอร์ชันล่าสุดแล้ว
```

หมายเหตุ

- **ครั้งแรกที่ใช้สคริปต์** (DB เคยรัน migration ด้วยมือมาก่อน ยังไม่มีตาราง `schema_migrations`) สคริปต์จะรันทุกไฟล์อีกรอบ —
  ปลอดภัย เพราะทุก migration เขียนให้รันซ้ำได้ (รอบสองไม่มีอะไรเปลี่ยน) จากนั้นจะข้ามเอง
- migration ไหนล้ม สคริปต์หยุดที่ไฟล์นั้นและไม่จดว่ารันแล้ว — แก้ปัญหาแล้วรันสคริปต์ใหม่ได้เลย
- ดูอย่างเดียวว่าจะรันอะไรบ้าง: `-DryRun`
- คอนเทนเนอร์ชื่ออื่น: `-Container ชื่อ` / ไม่รัน backfill: `-SkipBackfill`
- import สินค้าใหม่จาก Excel ชุดเก่า (จัดหมวดด้วยกฎเก่า) หลังรัน 015 ไปแล้ว ให้รันซ้ำ:
  `-Reapply 015_fix_misclassified_products.sql`

### เพิ่ม migration ใหม่

ตั้งชื่อเลขถัดไป (`016_อธิบายสั้น ๆ.sql`) เขียนให้รันซ้ำได้ (`IF NOT EXISTS`, `ON CONFLICT`, `UPDATE ... WHERE` ที่รอบสองไม่มีแถวให้แก้)
และแก้ `database/schema.sql` ให้ตรงด้วย (DB ใหม่สร้างจากไฟล์นี้) — แล้วรันสคริปต์ด้านบน

## สร้างฐานข้อมูลใหม่ตั้งแต่ศูนย์

```powershell
docker compose -f docker-compose.dev.yml up -d db                                   # สร้างตารางจาก database/schema.sql อัตโนมัติ
cd scraper/processing; py setup_db.py; cd ../..           # import สินค้า (คำนวณ display_brand ให้เอง)
powershell -ExecutionPolicy Bypass -File scripts/run-migrations.ps1
```
