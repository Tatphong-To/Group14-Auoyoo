# Auoyoo — ระบบแนะนำและเปรียบเทียบสินค้าไอที (Group 14)

**Auoyoo: IT Product Recommendation and Comparison System**
รายวิชา 02739499-64 โครงงานทางด้านเทคโนโลยีสารสนเทศ (Information Technology Project)

| รหัสนิสิต | ชื่อ-นามสกุล | ตำแหน่ง/หน้าที่รับผิดชอบ | GitHub |
|---|---|---|---|
| 6621600861 | นายทัตพงศ์ ทองยวง | Backend Developer (REST API, ระบบแนะนำ/AI, ฐานข้อมูล, Deploy) | [@Tatphong-To](https://github.com/Tatphong-To) |
| 6621604807 | นางสาวณัชชา รุนศรี | Frontend Developer (Angular, UX/UI): ออกแบบหน้าจอและ responsive, หน้าแรก/หมวดหมู่/รายละเอียด/เปรียบเทียบ/แชท AI/รายการโปรด/ประวัติ/โปรไฟล์, เชื่อมต่อ REST API, ทดสอบ (QA) | [@natcha-runsri](https://github.com/natcha-runsri) |

🌐 **เว็บไซต์ที่ deploy แล้ว:** <https://kinraidee.tech>
📘 **คู่มือการใช้งาน:** [Manual_Group14.pdf](Manual_Group14.pdf)

---

## สารบัญ

1. [ภาพรวมของระบบ (System Overview)](#1-ภาพรวมของระบบ-system-overview)
2. [โครงสร้างของระบบ (System Architecture)](#2-โครงสร้างของระบบ-system-architecture)
3. [เทคโนโลยีที่ใช้ในการพัฒนา (Tech Stack)](#3-เทคโนโลยีที่ใช้ในการพัฒนา-tech-stack)
4. [กระบวนการทำงานของระบบ (System Workflow)](#4-กระบวนการทำงานของระบบ-system-workflow)
5. [การติดตั้งและรันระบบ](#5-การติดตั้งและรันระบบ)

---

## 1) ภาพรวมของระบบ (System Overview)

### ที่มาและปัญหาที่ระบบต้องการแก้ไข

การเลือกซื้ออุปกรณ์ไอทีต้องพิจารณาราคา คุณลักษณะ และความเหมาะสมกับงาน แต่ข้อมูลสินค้าและราคากระจายอยู่ตามหลายร้าน
ผู้ซื้อต้องสลับดูหลายเว็บไซต์และเทียบสเปกด้วยตนเอง ซึ่งเสียเวลาและเทียบได้ยาก โดยเฉพาะผู้ที่ไม่คุ้นเคยกับสเปกสินค้า

Auoyoo รวบรวมข้อมูลสินค้าจากร้าน **JIB, Advice และ BaNANA** มาไว้ในแค็ตตาล็อกเดียว พร้อมเครื่องมือค้นหา ตัวกรอง
ตารางเปรียบเทียบ และระบบแนะนำที่ผู้ใช้พิมพ์ความต้องการเป็นภาษาธรรมชาติได้ ระบบคัดเลือกสินค้าจากข้อมูลในฐานข้อมูลเท่านั้น
ส่วนแบบจำลองภาษา (LLM) ทำหน้าที่เรียบเรียงคำอธิบาย คำแนะนำจึงอ้างอิงสินค้าที่มีอยู่จริง

> ระบบเป็นโปรเจกต์เพื่อการศึกษา ไม่มีการขายสินค้า ราคาที่แสดงเป็นข้อมูล ณ เวลาที่ดึงข้อมูล ไม่ใช่ราคาเรียลไทม์

### วัตถุประสงค์ของระบบ

1. ช่วยค้นหาและคัดเลือกสินค้าให้สัมพันธ์กับงบประมาณและการใช้งาน
2. นำเสนอราคาและคุณลักษณะสินค้าในรูปแบบที่เปรียบเทียบได้
3. แสดงคำแนะนำจากความต้องการที่ผู้ใช้พิมพ์เป็นภาษาธรรมชาติ
4. ลดการสลับค้นหาข้อมูลจากหลายแหล่ง

### กลุ่มผู้ใช้และบทบาทของแต่ละกลุ่ม

| กลุ่มผู้ใช้ | บทบาท / สิทธิ์ |
|---|---|
| **ผู้มาเยือน (Guest)** | ค้นหา กรอง ดูรายละเอียด และเปรียบเทียบสินค้า ใช้คำแนะนำและแชท AI ได้แบบจำกัดจำนวนครั้ง |
| **สมาชิก (Member)** | ทำได้ทุกอย่างของผู้มาเยือน และใช้ AI ได้มากขึ้น บันทึกรายการโปรด ดูประวัติการค้นหา/เข้าชม/เปรียบเทียบ/แชท พร้อมสถิติความสนใจ จัดการโปรไฟล์ เปลี่ยนรหัสผ่าน/อีเมล และลบบัญชี |
| **ผู้ดูแลระบบ (Administrator)** | ติดตั้งและดูแลเซิร์ฟเวอร์ รันโปรแกรมดึงข้อมูลและนำเข้าสินค้า รัน migration ของฐานข้อมูล และดูแลการ deploy (ดำเนินการผ่านเซิร์ฟเวอร์และสคริปต์ ไม่มีหน้าจอ admin บนเว็บ) |

| ความสามารถ | ผู้มาเยือน | สมาชิก |
|---|:---:|:---:|
| ค้นหา กรอง และดูรายละเอียดสินค้า | ✅ | ✅ |
| เปรียบเทียบสินค้า | ✅ | ✅ |
| คำแนะนำและแชท AI | ✅ (จำกัดอัตรา) | ✅ |
| รายการโปรด | ❌ | ✅ |
| ประวัติและสถิติความสนใจ | ❌ | ✅ |
| จัดการโปรไฟล์และบัญชี | ❌ | ✅ |

### รายการฟังก์ชันหลักของระบบ

| # | ฟังก์ชัน | รายละเอียด |
|---|---|---|
| 1 | ค้นหาและตัวกรองสินค้า | ค้นด้วยชื่อสินค้า เลือกหมวดหมู่ กรองตามแบรนด์และช่วงราคา เรียงลำดับและแบ่งหน้า |
| 2 | รายละเอียดสินค้า | ชื่อ รูป ราคา ร้านต้นทาง เวลาที่เก็บข้อมูล สเปก และลิงก์ไปยังร้าน |
| 3 | เปรียบเทียบสินค้า | ตารางเปรียบเทียบสเปกหลายรายการพร้อมกัน และสรุปจุดเด่นด้วย AI |
| 4 | แนะนำสินค้าและแชท AI | พิมพ์ความต้องการเป็นภาษาธรรมชาติ (≤ 300 ตัวอักษร) ระบบแยกเงื่อนไข คัดกรอง จัดอันดับ แล้วให้ LLM เรียบเรียงคำอธิบาย |
| 5 | บัญชีผู้ใช้ | สมัคร/เข้าสู่ระบบด้วยชื่อผู้ใช้และรหัสผ่าน หรือ Google Sign-In ลืมรหัสผ่าน (รหัสยืนยันทางอีเมล) แก้ไขโปรไฟล์และรูป ลบบัญชี |
| 6 | รายการโปรด | สมาชิกบันทึกและจัดการสินค้าที่สนใจ |
| 7 | ประวัติและสถิติ | ประวัติการค้นหา เข้าชม เปรียบเทียบ และแชท AI ที่บันทึกไว้ พร้อมสรุปความสนใจตามหมวดหมู่/ช่วงราคา |
| 8 | รวบรวมข้อมูลสินค้า | โปรแกรม Python ดึงข้อมูลจาก 3 ร้าน ล้างข้อมูล จัดหมวดหมู่ แก้ชื่อแบรนด์ แล้วนำเข้า PostgreSQL |

---

## 2) โครงสร้างของระบบ (System Architecture)

### แผนภาพสถาปัตยกรรม

```mermaid
flowchart TB
    U["👤 ผู้ใช้<br/>Web Browser"]

    subgraph VPS["VPS (kinraidee.tech)"]
        NG["Nginx (host)<br/>HTTPS / Let's Encrypt<br/>reverse proxy"]
        subgraph DC["Docker Compose (project: auoyoo)"]
            FE["Frontend container<br/>Nginx + Angular 19 (SPA)<br/>proxy /api → backend"]
            BE["Backend container<br/>Spring Boot 4.1 / Java 21<br/>REST API · JWT · Rate limit"]
            DB[("PostgreSQL 18<br/>products, users, favorites,<br/>ai_chat, user_activity ...")]
        end
    end

    subgraph EXT["บริการภายนอก"]
        OL["Ollama (LLM)<br/>qwen3.5:9b<br/>ผ่าน Tailscale (ส่วนเสริม)"]
        GG["Google Sign-In"]
        SM["SMTP (อีเมลรหัสยืนยัน)"]
        CL["Cloudinary (รูปโปรไฟล์)"]
    end

    subgraph ING["การนำเข้าข้อมูล (offline)"]
        RS["เว็บร้านค้า<br/>JIB · Advice · BaNANA"]
        PY["Python scraper<br/>Playwright · pandas<br/>clean · classify · brand"]
    end

    subgraph CICD["CI/CD"]
        GH["GitHub Actions<br/>CI: test + build"]
        GR["GHCR<br/>Docker images"]
    end

    U -- "HTTPS" --> NG --> FE
    FE -- "HTTP / JSON (/api)" --> BE
    BE -- "JPA / JDBC" --> DB
    BE -. "HTTP" .-> OL
    BE -. "ตรวจ ID token" .-> GG
    BE -. "SMTP" .-> SM
    BE -. "HTTPS" .-> CL
    RS --> PY -- "psycopg (import)" --> DB
    GH -- "push image" --> GR
    GH -- "ssh: compose pull/up" --> DC
    GR -. "pull" .-> DC
```

- ผู้ใช้เข้าเว็บผ่าน HTTPS ที่ Nginx บนเครื่อง VPS ซึ่งส่งต่อไปยัง container frontend (ผูกพอร์ต `127.0.0.1:8088`)
- container frontend เสิร์ฟไฟล์ Angular และส่งต่อคำขอ `/api/*` ไปยัง backend ภายในเครือข่าย Docker (backend และ DB ไม่เปิดพอร์ตออกนอกเครื่อง)
- backend กรองและจัดอันดับสินค้าจากแค็ตตาล็อกก่อน แล้วจึงเรียก Ollama เพื่อเรียบเรียงคำอธิบาย หาก Ollama ไม่พร้อม ระบบใช้ข้อความสำรองแทน (เส้นประ = ส่วนเสริมตามการตั้งค่า)
- ข้อมูลสินค้าเข้าสู่ระบบผ่านโปรแกรม Python ที่แยกจากบริการเว็บ

### โครงสร้างโฟลเดอร์ของโปรเจกต์

```text
Group14-Auoyoo/
├── README.md                     # เอกสารนี้
├── Manual_Group14.pdf            # คู่มือการใช้งาน
├── docker-compose.yml            # Production: db + backend + frontend (image จาก GHCR)
├── docker-compose.dev.yml        # Development: PostgreSQL + pgAdmin
├── .env.example                  # ตัวอย่างตัวแปรสภาพแวดล้อม (ไฟล์ .env จริงไม่อยู่ใน repo)
├── .github/workflows/
│   ├── ci.yml                    # CI: ทดสอบ backend/frontend/scraper และ build Docker image
│   └── deploy.yml                # CD: push image ขึ้น GHCR แล้ว ssh deploy เข้า VPS
├── backend/                      # Spring Boot REST API
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main/java/com/itproject/backend/
│       ├── controller/           # REST endpoints (Auth, Product, Recommendation, Favorite, History, User ...)
│       ├── service/              # business logic: ค้นหา, เปรียบเทียบ, แนะนำ/จัดอันดับ, บัญชี
│       ├── llm/                  # เชื่อมต่อ Ollama, สร้าง prompt, ตรวจ/ทำความสะอาดคำตอบ
│       ├── repository/           # Spring Data JPA
│       ├── entity/  dto/         # JPA entities และ request/response objects
│       ├── security/  config/    # JWT, Spring Security, rate limit, CORS
│       └── storage/ util/ validation/ exception/
├── frontend/                     # Angular 19 SPA
│   ├── Dockerfile  nginx.conf    # build แล้วเสิร์ฟด้วย Nginx + proxy /api
│   └── src/app/
│       ├── pages/                # หน้าแรก, หมวดหมู่, รายละเอียด, เปรียบเทียบ, แนะนำ/แชท, โปรด, ประวัติ, โปรไฟล์
│       ├── components/           # ส่วนประกอบ UI ที่ใช้ซ้ำ
│       ├── services/             # เรียก REST API
│       ├── guards/  interceptors/# ป้องกันหน้าที่ต้องล็อกอิน, แนบ token / refresh token
│       └── models/ pipes/ validators/ config/
├── database/
│   ├── schema.sql                # สร้างตารางทั้งหมด (ใช้ตอนสร้าง DB ใหม่)
│   └── migrations/               # สคริปต์ปรับโครงสร้าง DB ที่มีอยู่แล้ว (001_… → 017_…)
├── scraper/                      # รวบรวมข้อมูลสินค้า (Python)
│   ├── scrapers/                 # jib.py, advice.py, banana.py
│   ├── processing/               # clean_data, classify (จัดหมวด), brand_resolver, setup_db (import)
│   └── tests/
├── deploy/                       # nginx.conf ของ host และสคริปต์สร้าง .env บน VPS
├── scripts/                      # run-migrations.ps1, test-db.ps1, sonar-scan.ps1, ชุดทดสอบระบบแนะนำ
├── tools/llm-eval/               # เครื่องมือประเมิน/เปรียบเทียบโมเดล LLM
└── docs/                         # คู่มือ, รายงาน, ภาพหน้าจอ, DEVELOPMENT.md
```

### โครงสร้างฐานข้อมูล

```mermaid
erDiagram
    users ||--o{ favorites : "บันทึก"
    products ||--o{ favorites : "ถูกบันทึก"
    users ||--o{ refresh_token : "มี session"
    users ||--o{ verification_code : "ขอรหัสยืนยัน"
    users ||--o{ ai_chat : "สนทนา"
    ai_chat ||--o{ ai_chat_message : "ประกอบด้วย"
    users ||--o{ user_activity : "ทำกิจกรรม"
    products |o--o{ user_activity : "ถูกค้น/เข้าชม"
    ai_chat |o--o{ user_activity : "ที่มาของการค้นหา"
    category_menu |o--o{ category_menu : "parent"
    category_group |o--o{ category_group : "parent"

    products {
        serial id PK
        text category
        text brand
        text display_brand
        text product_name
        text specification
        numeric price_min
        numeric price_max
        text url UK
        text image
        timestamp scrape_datetime
        text source
        boolean exclude_from_recommend
    }
    users {
        bigserial id PK
        varchar username UK
        varchar email UK
        varchar password "null = Google only"
        varchar full_name
        varchar role "USER / ADMIN"
        text avatar_url
        varchar google_sub
        timestamp credentials_changed_at
    }
    favorites {
        bigserial id PK
        bigint user_id FK
        int product_id FK
        timestamp created_at
    }
    refresh_token {
        bigserial id PK
        bigint user_id FK
        varchar token_hash UK
        boolean remember_me
        timestamp expires_at
        boolean revoked
    }
    verification_code {
        bigserial id PK
        bigint user_id FK
        varchar purpose
        varchar target_email
        varchar code_hash
        timestamp expires_at
        int attempts
        boolean used
    }
    ai_chat {
        bigserial id PK
        bigint user_id FK
        varchar client_key
        timestamptz updated_at
    }
    ai_chat_message {
        bigserial id PK
        bigint chat_id FK
        varchar role "USER / BOT"
        text text
        text products "JSON"
    }
    user_activity {
        bigserial id PK
        bigint user_id FK
        varchar type "SEARCH / VIEW"
        varchar source
        varchar query_text
        int product_id FK
        text category
        numeric price
        numeric budget_min
        numeric budget_max
        varchar compare_ids
        bigint chat_id FK
    }
    category_menu {
        bigserial id PK
        text name
        text icon
        text slug UK
        bigint parent_id FK
        text category_key
        int sort_order
    }
    category_group {
        bigserial id PK
        text name
        bigint parent_id FK
        text category_key
        int sort_order
    }
```

| Table | คำอธิบาย |
|---|---|
| `products` | สินค้าที่นำเข้าจาก 3 ร้าน: หมวดหมู่ แบรนด์ (`display_brand` = แบรนด์ที่แก้แล้ว) สเปก ราคาต่ำสุด/สูงสุด URL ร้าน (ไม่ซ้ำ) รูป ร้านต้นทาง เวลาที่ดึงข้อมูล และธง `exclude_from_recommend` สำหรับสินค้าที่แสดงในแค็ตตาล็อกแต่ไม่นำไปจัดอันดับ |
| `users` | บัญชีสมาชิก: ชื่อผู้ใช้ อีเมล รหัสผ่าน (hash, เป็น null ได้ถ้าสมัครด้วย Google) บทบาท รูปโปรไฟล์ (Cloudinary) และ `credentials_changed_at` ใช้ยกเลิก token เก่าหลังเปลี่ยนรหัสผ่าน |
| `favorites` | รายการโปรดของสมาชิก (user ↔ product, ห้ามซ้ำคู่เดิม) |
| `refresh_token` | refresh token ที่เก็บเป็น hash ฝั่งเซิร์ฟเวอร์ ใช้ต่ออายุ session และเพิกถอนเมื่อออกจากระบบ |
| `verification_code` | รหัสยืนยันทางอีเมล (hash) สำหรับรีเซ็ตรหัสผ่าน เปลี่ยนรหัสผ่าน หรือเปลี่ยนอีเมล พร้อมวันหมดอายุและจำนวนครั้งที่ลอง |
| `ai_chat` | ห้องแชท AI ที่บันทึกไว้ของสมาชิก |
| `ai_chat_message` | ข้อความในแชท (ผู้ใช้/บอท) และรายการสินค้าที่แนะนำ ณ ตอนนั้น (JSON) |
| `user_activity` | ประวัติกิจกรรม: การค้นหา (คำค้น งบประมาณ) การเข้าชมสินค้า การเปรียบเทียบ — ใช้แสดงหน้าประวัติและสถิติความสนใจ |
| `category_menu` | เมนูหมวดหมู่แบบลำดับชั้น (ชื่อ ไอคอน slug) ที่ใช้แสดงบนเว็บ และจับคู่กับ `products.category` ผ่าน `category_key` |
| `category_group` | กลุ่มหมวดหมู่แบบลำดับชั้น (โครงสร้างเดิม ใช้จัดกลุ่มหมวดสินค้า) |
| `schema_migrations` | บันทึกไฟล์ migration ที่รันแล้ว (สร้างโดย `scripts/run-migrations.ps1`) |

---

## 3) เทคโนโลยีที่ใช้ในการพัฒนา (Tech Stack)

| ส่วน | เทคโนโลยี | เวอร์ชัน |
|---|---|---|
| **Frontend** | Angular | 19.2 |
| | TypeScript | 5.7 |
| | RxJS | 7.8 |
| | Node.js (สำหรับ build) | 22 |
| **Backend** | Java | 21 |
| | Spring Boot (Web, Data JPA, Security, Validation, Mail, Actuator) | 4.1.1 |
| | JJWT (JSON Web Token) | 0.12.5 |
| | springdoc-openapi (Swagger UI) | — |
| | Maven | 3.9 |
| **AI** | Ollama + โมเดล qwen3.5:9b | — |
| **Database** | PostgreSQL | 18 |
| **Data ingestion** | Python 3 + Playwright, pandas, psycopg | — |
| **Integrations** | Google Sign-In, SMTP, Cloudinary | — |
| **Deploy** | Hostinger VPS (โดเมน kinraidee.tech) | — |
| | OS | Ubuntu |
| | Web Server: Nginx (host, reverse proxy + HTTPS ด้วย Let's Encrypt/Certbot) | — |
| | Web Server: Nginx ใน container frontend | 1.27 |
| | Docker + Docker Compose | — |
| | GitHub Actions (CI/CD) + GitHub Container Registry (GHCR) | — |
| | Tailscale (เชื่อม VPS กับเครื่องที่รัน Ollama) | — |
| **เครื่องมือพัฒนา** | Visual Studio Code, Git / GitHub, Docker Desktop, pgAdmin 4, SonarQube, JUnit, Jasmine/Karma, pytest | — |

---

## 4) กระบวนการทำงานของระบบ (System Workflow)

### ภาพรวมการทำงานของทั้งระบบ (Use Case Diagram)

```mermaid
flowchart LR
    G(["👤 ผู้มาเยือน"])
    M(["👤 สมาชิก"])
    A(["🛠️ ผู้ดูแลระบบ"])

    subgraph SYS["ระบบ Auoyoo"]
        UC1(["ค้นหา / กรองสินค้า"])
        UC2(["ดูรายละเอียดสินค้า"])
        UC3(["เปรียบเทียบสินค้า"])
        UC4(["ขอคำแนะนำ / แชท AI"])
        UC5(["สมัคร / เข้าสู่ระบบ<br/>(รวม Google Sign-In)"])
        UC6(["จัดการรายการโปรด"])
        UC7(["ดูประวัติและสถิติ"])
        UC8(["จัดการโปรไฟล์ / บัญชี"])
        UC9(["ดึงและนำเข้าข้อมูลสินค้า"])
        UC10(["deploy / ดูแลฐานข้อมูล"])
    end

    G --- UC1 & UC2 & UC3 & UC4 & UC5
    M --- UC1 & UC2 & UC3 & UC4
    M --- UC6 & UC7 & UC8
    A --- UC9 & UC10
```

### ภาพรวมการไหลของข้อมูล

```mermaid
flowchart LR
    S["เว็บร้านค้า"] -->|scrape| P["Python<br/>clean · classify · brand"] -->|import| D[("PostgreSQL")]
    U["ผู้ใช้"] -->|ค้นหา / เปรียบเทียบ / ถาม AI| F["Angular"] -->|REST /api| B["Spring Boot"]
    B -->|query| D
    B -->|ข้อเท็จจริงของสินค้าที่เลือกแล้ว| L["Ollama"]
    L -->|คำอธิบาย| B -->|JSON| F -->|แสดงผล| U
    B -->|บันทึกประวัติ/โปรด| D
```

### กระบวนการของฟังก์ชันหลัก

#### ฟังก์ชันที่ 1: ค้นหาและกรองสินค้า

1. ผู้ใช้พิมพ์ชื่อสินค้าในช่องค้นหา หรือเลือกหมวดหมู่จากหน้าแรก/เมนู
2. Angular เรียก `GET /api/products` พร้อมพารามิเตอร์ คำค้น หมวดหมู่ แบรนด์ ช่วงราคา การเรียงลำดับ และหน้า
3. Spring Boot (`ProductController` → service) สร้างเงื่อนไขค้นหา แล้ว query ตาราง `products` ผ่าน JPA โดยจัดการสินค้าที่ไม่มีราคาให้อยู่ท้ายเมื่อเรียงตามราคา
4. backend ส่งผลลัพธ์แบบแบ่งหน้า (JSON) กลับมา หน้าหมวดหมู่แสดง 9 รายการต่อหน้า พร้อมตัวกรองแบรนด์และราคา
5. ถ้าผู้ใช้เป็นสมาชิก ระบบบันทึกการค้นหาลง `user_activity` เพื่อแสดงในหน้าประวัติ
6. ผู้ใช้คลิกสินค้า → `GET /api/products/{id}` แสดงรายละเอียด ร้านต้นทาง และลิงก์ไปยังร้าน (สมาชิกถูกบันทึกเป็นการเข้าชม)

```mermaid
sequenceDiagram
    actor U as ผู้ใช้
    participant F as Angular
    participant B as Spring Boot
    participant D as PostgreSQL
    U->>F: พิมพ์คำค้น / เลือกหมวด / ตั้งตัวกรอง
    F->>B: GET /api/products?keyword=&category=&brand=&minPrice=&maxPrice=&sort=&page=
    B->>D: SELECT ... FROM products WHERE ...
    D-->>B: รายการสินค้า + จำนวนทั้งหมด
    opt เป็นสมาชิก
        B->>D: INSERT user_activity (SEARCH)
    end
    B-->>F: JSON (page)
    F-->>U: แสดงรายการสินค้า
```

#### ฟังก์ชันที่ 2: เปรียบเทียบสินค้า

1. ผู้ใช้กดเพิ่มสินค้าเข้ารายการเปรียบเทียบจากหน้ารายการหรือหน้ารายละเอียด (เลือกได้สูงสุด 4 รายการ)
2. เมื่อเปิดหน้าเปรียบเทียบ Angular เรียก `GET /api/products/compare-table` พร้อมรหัสสินค้า
3. backend ตรวจรหัสสินค้า ดึงข้อมูลจาก `products` แยกสเปกออกเป็นคุณลักษณะ แล้วสร้างแถวเปรียบเทียบพร้อมราคาและจุดเด่น
4. หน้าเว็บแสดงตารางที่จัดคุณลักษณะเป็นแถว สินค้าเป็นคอลัมน์ (คุณลักษณะที่ไม่มีข้อมูลเว้นว่าง)
5. ผู้ใช้ขอสรุปด้วย AI ได้ (`POST /api/recommend/compare-analysis`, ถามต่อด้วย `/compare-ask`): backend ส่งข้อเท็จจริงของสินค้าชุดนี้ให้ Ollama สรุปจุดเด่น/ความต่าง และผู้ใช้ถาม AI ต่อเกี่ยวกับชุดสินค้านี้ได้
6. ถ้าเป็นสมาชิก ระบบบันทึกการเปรียบเทียบลง `user_activity` (`compare_ids`)

```mermaid
sequenceDiagram
    actor U as ผู้ใช้
    participant F as Angular
    participant B as Spring Boot
    participant D as PostgreSQL
    participant L as Ollama
    U->>F: เลือกสินค้า 2–4 รายการ → เปิดหน้าเปรียบเทียบ
    F->>B: GET /api/products/compare-table?ids=...
    B->>D: SELECT products WHERE id IN (...)
    D-->>B: ข้อมูลสินค้า
    B-->>F: แถวสเปก + ราคา + จุดเด่น
    F-->>U: แสดงตารางเปรียบเทียบ
    U->>F: ขอสรุปด้วย AI
    F->>B: POST /api/recommend/compare-analysis
    B->>L: ข้อเท็จจริงของสินค้า (prompt)
    L-->>B: ข้อความสรุป
    B-->>F: สรุปที่ผ่านการตรวจ/ทำความสะอาดแล้ว
    F-->>U: แสดงสรุป AI
```

#### ฟังก์ชันที่ 3: แนะนำสินค้าและแชท AI

1. ผู้ใช้พิมพ์ความต้องการเป็นภาษาธรรมชาติ (ไม่เกิน 300 ตัวอักษร) เช่น "โน้ตบุ๊กทำงานกราฟิก งบ 30,000"
2. Angular เรียก `POST /api/recommend/query` (ผู้มาเยือนมีโควตาฝั่งเบราว์เซอร์ และ API จำกัดอัตราต่อ IP/ต่อสมาชิก)
3. ตัวแยกคำขอ (parser) ระบุ หมวดหมู่ งบประมาณ แบรนด์ จำนวน และสเปกที่ต้องการ ถ้าข้อความกำกวมหรือไม่ระบุหมวด ระบบถามข้อมูลเพิ่ม
4. `RecommendationService` กรองสินค้าจาก `products` ตามเงื่อนไข (ไม่รวมรายการ `exclude_from_recommend`) แล้ว `FeatureRanker` จัดอันดับตามคุณลักษณะและกฎที่กำหนด ถ้าไม่พบสินค้าที่ตรงเงื่อนไข ระบบแจ้งว่าไม่พบ ไม่ฝืนแนะนำ
5. backend ส่งข้อเท็จจริงของสินค้าที่เลือกแล้วให้ Ollama เรียบเรียงคำอธิบาย (LLM ไม่ได้เลือกสินค้าเอง) แล้วตรวจและทำความสะอาดข้อความก่อนส่งกลับ ถ้า Ollama ไม่พร้อม ใช้ข้อความสำรองแทน
6. หน้าเว็บแสดงคำอธิบายพร้อมการ์ดสินค้าที่แนะนำ สมาชิกจะถูกบันทึกแชทลง `ai_chat` / `ai_chat_message` และการค้นหาลง `user_activity` เพื่อเปิดดูย้อนหลังในหน้าประวัติ

```mermaid
sequenceDiagram
    actor U as ผู้ใช้
    participant F as Angular
    participant B as Spring Boot
    participant D as PostgreSQL
    participant L as Ollama
    U->>F: พิมพ์ "โน้ตบุ๊กทำกราฟิก งบ 30,000"
    F->>B: POST /api/recommend/query
    B->>B: rate limit + parse (หมวด, งบ, แบรนด์, สเปก)
    alt เงื่อนไขไม่พอ
        B-->>F: ขอข้อมูลเพิ่ม
    else เงื่อนไขครบ
        B->>D: กรองสินค้าตามเงื่อนไข
        D-->>B: สินค้าที่ผ่านเงื่อนไข
        B->>B: FeatureRanker จัดอันดับ
        B->>L: ข้อเท็จจริงของสินค้าที่เลือก
        L-->>B: คำอธิบาย (หรือ timeout → ข้อความสำรอง)
        opt เป็นสมาชิก
            B->>D: บันทึก ai_chat / ai_chat_message / user_activity
        end
        B-->>F: สินค้าที่แนะนำ + คำอธิบาย
    end
    F-->>U: แสดงคำแนะนำ
```

#### ฟังก์ชันที่ 4: สมัครสมาชิก เข้าสู่ระบบ และรายการโปรด

1. ผู้ใช้สมัครด้วยชื่อผู้ใช้ อีเมล และรหัสผ่าน (ตรวจความแข็งแรง) หรือกด Google Sign-In
2. เมื่อเข้าสู่ระบบสำเร็จ backend ออก **access token (JWT อายุสั้น)** ซึ่ง frontend เก็บไว้ในหน่วยความจำ และ **refresh token** ใน HttpOnly cookie ที่เก็บ hash ไว้ในตาราง `refresh_token`
3. ทุกคำขอที่ต้องยืนยันตัวตน interceptor ของ Angular แนบ access token ให้ Spring Security ตรวจ JWT เมื่อ token หมดอายุ frontend ขอ token ใหม่ด้วย refresh token อัตโนมัติ
4. สมาชิกกดหัวใจที่สินค้า → `POST /api/favorites` → บันทึกลง `favorites` (backend ตรวจว่าเป็นข้อมูลของผู้ใช้คนนั้นเท่านั้น)
5. เมื่อออกจากระบบ เปลี่ยนรหัสผ่าน หรือลบบัญชี เซิร์ฟเวอร์เพิกถอน refresh token และ token เก่าใช้ไม่ได้อีก

---

## 5) การติดตั้งและรันระบบ

### รันบนเครื่องสำหรับพัฒนา

ต้องมี Docker Desktop, Java 21, Node.js 22, Python 3 และสร้างไฟล์ `.env` จาก `.env.example`

```powershell
docker compose -f docker-compose.dev.yml up -d db                     # PostgreSQL (สร้างตารางจาก schema.sql)
powershell -ExecutionPolicy Bypass -File scripts/run-migrations.ps1   # อัปเดต DB เป็นเวอร์ชันล่าสุด
cd backend;  ./mvnw spring-boot:run                                   # API ที่ http://localhost:8080
cd frontend; npm install; npm start                                   # เว็บที่ http://localhost:4200
```

รายละเอียดการสร้างฐานข้อมูล นำเข้าสินค้า และเพิ่ม migration ดูที่ [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md)

### Deploy (Production)

push เข้า branch `deploy/docker-cicd` → **CI** (`ci.yml`) ทดสอบและ build → **Deploy** (`deploy.yml`) build image ขึ้น GHCR
แล้ว ssh เข้า VPS รัน `docker compose pull && docker compose up -d` ใน `~/app` — Nginx บน host ทำ HTTPS และส่งต่อเข้า `127.0.0.1:8088`

> ⚠️ ไฟล์ `.env` รหัสผ่าน และ API key ไม่ถูก commit ลง repo — ใช้ `.env.example` เป็นแม่แบบ และเก็บค่าจริงไว้ใน GitHub Secrets / บน VPS
