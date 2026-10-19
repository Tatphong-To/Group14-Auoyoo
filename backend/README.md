# IT Project Backend

Spring Boot REST API สำหรับข้อมูลสินค้า IT (scrape มาจาก Advice, Banana, JIB)

## Run

cd ..
.\load-env.ps1
cd backend
.\mvnw.cmd spring-boot:run


## API Docs
- Swagger UI: http://localhost:8080/swagger-ui.html
- Health Check: http://localhost:8080/actuator/health

## Endpoints

| Method | Path | คำอธิบาย |
|---|---|---|
| GET | `/api/products` | list/filter สินค้า (category, brand, minPrice, maxPrice, page, size, sort) |
| GET | `/api/products/search?q=` | ค้นหาจากชื่อสินค้า |
| GET | `/api/products/compare?ids=1,2,3` | ดึงหลายชิ้นสำหรับเปรียบเทียบ |
| GET | `/api/products/{id}` | สินค้าชิ้นเดียว |
| DELETE | `/api/products/{id}` | **ปิดใช้งาน** — ไม่เปิดให้ลบสินค้าผ่าน API ทุก role รวม ADMIN (ไม่มี token ได้ 401, มี token ได้ 403); แก้ข้อมูลผิดทางฐานข้อมูลโดยผู้ดูแลระบบ |
| GET | `/api/categories` | 12 หมวด + จำนวนสินค้าต่อหมวด |
| GET | `/api/brands?category=` | รายชื่อแบรนด์ในหมวดนั้น |
| POST | `/api/recommend/query` | AI แนะนำสินค้าจากข้อความ `{ "message": "..." }` |
| GET | `/api/recommend/auto` | AI แนะนำอัตโนมัติ (ล็อกอิน = ตามหมวดที่กดถูกใจ, ไม่ล็อกอิน = สินค้าใหม่ล่าสุด) |
| GET | `/api/recommend/compare-explain?ids=1,2` | AI อธิบายผลเปรียบเทียบสินค้า |

## AI แนะนำสินค้า (Ollama)

ฟีเจอร์ `/api/recommend/*` ใช้ LLM ที่รันในเครื่องผ่าน [Ollama](https://ollama.com)
backend สตาร์ทได้ตามปกติแม้ไม่มี Ollama — แค่ endpoint กลุ่มนี้จะตอบ `503 บริการ AI ไม่พร้อมใช้งาน`

1. ติดตั้ง Ollama แล้วเปิดให้ทำงาน (ค่าเริ่มต้นฟังที่ `http://localhost:11434`)
2. ดึงโมเดล: `ollama pull qwen2.5:7b`
3. (ไม่บังคับ) override ผ่าน environment variable / `.env`:

| ตัวแปร | ค่าเริ่มต้น |
|---|---|
| `OLLAMA_BASE_URL` | `http://localhost:11434` |
| `OLLAMA_MODEL` | `qwen2.5:7b` |
| `OLLAMA_TIMEOUT_MS` | `120000` |

### การป้องกันการใช้งานเกิน (ตั้งค่าใน `application.properties`)

| ค่า | เริ่มต้น | ผลเมื่อเกิน |
|---|---|---|
| `app.recommend.max-message-length` | 300 ตัวอักษร | 400 |
| `app.recommend.max-compare-ids` | 5 ชิ้น | 400 |
| `app.recommend.rate-limit.guest-per-window` | 10 ครั้ง/ชม. ต่อ IP | 429 + `Retry-After` |
| `app.recommend.rate-limit.user-per-window` | 30 ครั้ง/ชม. ต่อผู้ใช้ | 429 + `Retry-After` |
| `llm.max-concurrent` | เรียก Ollama พร้อมกันได้ 2 | 503 "ระบบกำลังยุ่ง" |

- rate limit เก็บใน memory ของ backend ตัวเดียว (restart แล้วนับใหม่, หลาย instance นับแยกกัน)
- ใช้ IP จาก connection จริงเสมอ ถ้า deploy หลัง reverse proxy ให้ตั้ง `app.recommend.rate-limit.trust-forwarded-for=true`
  (เฉพาะเมื่อ proxy เขียนทับ `X-Forwarded-For` เอง ไม่งั้น client ปลอม header หนี limit ได้)

## Response ตัวอย่าง Error
```json
{
  "timestamp": "...",
  "status": 404,
  "error": "Not Found",
  "message": "Product not found: 9999"
}
```

## หมายเหตุ
- ข้อมูลสินค้ามาจาก scraper (`/scraper`) ผ่าน `setup_db.py` ไม่ควร insert ตรงผ่าน API
- DELETE ยังไม่มี authentication ป้องกัน — ใช้ระวังตอน deploy จริง