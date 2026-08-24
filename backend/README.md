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
| DELETE | `/api/products/{id}` | ลบสินค้า (ใช้ตอนข้อมูลผิดพลาด) |
| GET | `/api/categories` | 12 หมวด + จำนวนสินค้าต่อหมวด |
| GET | `/api/brands?category=` | รายชื่อแบรนด์ในหมวดนั้น |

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