# สคริปต์ทดสอบ AI แนะนำสินค้า

ใช้ทดสอบ `/api/recommend/query` กับ backend ที่รันอยู่จริง ซึ่งจะใช้ Ollama ตัวจริงหรือตัวปลอมก็ได้
บันทึกงานภาพรวมอยู่ที่ [docs/work-log-2026-09-28.md](../../docs/work-log-2026-09-28.md)

## ต้องมีก่อน

- Python 3 (สคริปต์ส่วนใหญ่ใช้แค่ standard library)
- Docker container `itproject_db` ต้องรันอยู่ (`spec_survey.py` ใช้ `docker exec`)
- เปิด backend ที่ port 8080 โดยตั้ง rate limit ของ guest ให้สูงไว้ ไม่งั้นผู้ใช้ guest จะโดนจำกัดที่ 10 ครั้งต่อชั่วโมง

```bash
cd "/d/IT Project/Auoyoo-Project"; set -a; . ./.env; set +a
export APP_RECOMMEND_RATE_LIMIT_GUEST_PER_WINDOW=5000
cd backend && ./mvnw -q spring-boot:run
```

ตอนปิด ให้ kill process ตาม port 8080 ถ้าหยุดแค่ shell ตัว backend จะยังค้างอยู่
บน Windows รันสคริปต์ Python ด้วย `PYTHONIOENCODING=utf-8` ไม่งั้นภาษาไทยจะ error ตอนพิมพ์ออกจอ

## สคริปต์

| ไฟล์ | ใช้ทำอะไร | วิธีรัน |
|---|---|---|
| `runtests.sh` | รัน test backend ทั้งหมด แล้วสรุปจำนวนและตัวที่ fail | `bash scripts/recommend-testing/runtests.sh` |
| `explore.py` | ชุดทดสอบ A/B ประมาณ 140 เคส (A = ตรวจอัตโนมัติ, B = ต้องอ่านทวนเอง) | `python explore.py out.jsonl A1 A2-7 A6 B CONC SEQ > out.txt` |
| `verify_part1.py` | ตรวจว่าคำบรรยายไม่มี "ไม่ระบุแบรนด์" และไม่มีสินค้าผิดหมวดปนมา | `python verify_part1.py out.jsonl` |
| `persona_compare.py` | เทียบผลแบบไม่ระบุอาชีพ / โปรแกรมเมอร์ / นักตัดต่อ | `python persona_compare.py out.jsonl` |
| `spec_survey.py` | สำรวจว่าแกะ RAM/CPU/GPU จากสเปกใน DB ได้กี่ % (อ่านอย่างเดียว) | `python spec_survey.py` |
| `probe.py` | ยิงคำถามทีละข้อความ หรือยิงพร้อมกัน | `python probe.py "หูฟัง งบ 1000"`, `python probe.py --concurrent 5 "จอ"` |
| `fake_ollama.py` | Ollama ปลอม ใช้ทดสอบ error path โดยอ่านโหมดจาก `mode.txt` (ok / slow / malformed / http500 / notfound) | `python fake_ollama.py 11500` แล้วเปิด backend ด้วย `OLLAMA_BASE_URL=http://localhost:11500` |
| `bench2.py` | ยิงคำถามชุดเดิม N รอบ แล้วตรวจว่า LLM แต่งข้อมูลหรือไม่ (ใช้ตอนเทียบโมเดล) | `python bench2.py <backend.log> out.json <model> <runs>` |
| `price_dist.py` | ดูการกระจายราคาต่อหมวดจากไฟล์ Excel ที่ clean แล้ว | `python price_dist.py` |

### explore.py

- ค่า P30/P70 ในสคริปต์ต้องตรงกับ DB ตอนนั้น ค่าปัจจุบันเป็นค่าหลังรัน migration 006
- ถ้าข้อมูลใน DB เปลี่ยน ให้คำนวณใหม่ด้วย query เดียวกับ `ProductRepository.findPricePercentilesByCategoryKey` แล้วปัดเป็นจำนวนเต็ม

## results/ — ผลรอบล่าสุดไว้ใช้เทียบ

| ไฟล์ | คืออะไร |
|---|---|
| `explore-ab.jsonl` / `explore-ab.txt` | ชุด A/B 140 เคส ก่อนแก้รอบ `e76fc52` ได้ HTTP 200 ทุกเคส เคสที่ตรวจอัตโนมัติได้ผ่าน 85/87 |
| `verify_part1.jsonl` | ตรวจ narration และสินค้าผิดหมวด หลังรัน migration 006 |
| `persona_compare2.jsonl` | ผลจัดลำดับตามอาชีพ (ฟีเจอร์ที่ยังไม่ commit) |

## rollback/ — ใช้ย้อน migration ถ้าจำเป็น

| ไฟล์ | คืออะไร |
|---|---|
| `gpu_ids_before_005.txt` | id ของการ์ดจอ 75 ชิ้นที่ 005 ย้ายออกจาก Monitor ถ้าจะย้อนให้ตั้ง category กลับเป็น `Monitor` |
| `before_006_id_category.csv` | `id,category` เดิมของสินค้าที่ 006 แตะ ก่อนรัน 006 |
