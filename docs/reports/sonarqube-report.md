---
title: "รายงานผลการวิเคราะห์คุณภาพโค้ดด้วย SonarQube"
subtitle: "โปรเจกต์ Auoyoo"
---

# 1. ข้อมูลโครงการและการสแกน

| รายการ | รายละเอียด |
|---|---|
| เครื่องมือ | SonarQube Community Build เวอร์ชัน 26.10.0.133078 (รันใน Docker บนเครื่องผู้พัฒนา) |
| ตัวสแกน | SonarScanner CLI (Docker image `sonarsource/sonar-scanner-cli`) |
| Project key | `auoyoo` |
| การสแกนก่อนแก้ | 2026-10-31 ประมาณ 04:20 น. (เวลาไทย) ที่ commit `28232a9` |
| การสแกนหลังแก้ (ล่าสุด) | 2026-10-31 04:51:47 น. (เวลาไทย) โค้ดตรงกับ commit `5d9bd34` ("fix: resolve new SonarQube issues") |
| ช่วงโค้ดใหม่ (New code) | นับจากเวอร์ชันก่อนหน้า (Previous version) วันที่ 2026-10-17 |
| ส่วนที่สแกน | `backend/src/main` (Java / Spring Boot), `frontend/src` (TypeScript / Angular), `scraper` (Python), `tools/llm-eval` (Python) |
| รายงาน coverage ที่ส่งเข้า | JaCoCo (backend), lcov จาก Karma (frontend), coverage.py XML (scraper) — `tools/llm-eval` ไม่นับ coverage |

> หมายเหตุ: เวลาสแกนได้มาจากเวลาที่ issue ถูกสร้าง/ปิดใน SonarQube และจาก log ของตัวสแกน
> เพราะ token ที่ใช้อ่านประวัติการวิเคราะห์ (`project_analyses`) ไม่ได้ (ตอบ 403)

# 2. ผล Quality Gate

ผลล่าสุด: **ผ่าน (Passed)** — ก่อนแก้ไข: **ไม่ผ่าน (Failed)**

| เงื่อนไข (โค้ดใหม่) | เกณฑ์ | ก่อนแก้ | หลังแก้ | สถานะหลังแก้ |
|---|---|---|---|---|
| Coverage on new code | ต้องไม่ต่ำกว่า 80% | 90.3% | 90.7% | ผ่าน |
| Duplicated lines on new code | ต้องไม่เกิน 3% | 0.0175% | 0.0172% | ผ่าน |
| Issues ใหม่ (new violations) | ต้องเป็น 0 | 8 | 0 | ผ่าน |

สาเหตุที่ไม่ผ่านในรอบแรกมีข้อเดียว คือมี issue ใหม่ 8 รายการ (ดูหัวข้อ 4)

# 3. เปรียบเทียบตัวชี้วัดก่อนและหลังแก้ไข

| ตัวชี้วัด | ก่อนแก้ (`28232a9`) | หลังแก้ (`5d9bd34`) |
|---|---|---|
| Bugs | 4 | 0 |
| Vulnerabilities | 2 | 0 |
| Security Hotspots | 0 | 0 |
| Code Smells | 2 | 0 |
| Coverage รวม | 78.6% | 78.7% |
| Line coverage | 81.2% | 81.2% |
| Branch coverage | ไม่มีข้อมูล | 73.3% |
| Coverage on new code | 90.3% | 90.7% |
| Duplications | 3.1% | 3.1% |
| บรรทัดโค้ด (LOC, ไม่นับคอมเมนต์/บรรทัดว่าง) | 24,931 | 24,930 |
| Reliability rating | D | A |
| Security rating | C | A |
| Maintainability rating | A | A |
| Security review rating | A | A |

ข้อมูลเพิ่มเติมหลังแก้: บรรทัดที่ต้องครอบคลุมด้วยเทสต์ 8,614 บรรทัด ยังไม่ครอบคลุม 1,617 บรรทัด

# 4. รายการ issue ที่พบและวิธีแก้ (8 รายการ)

| # | ไฟล์ : บรรทัด | กฎ | ประเภท / ความรุนแรง | อธิบาย | วิธีแก้ |
|---|---|---|---|---|---|
| 1 | `frontend/.../login.component.html` : 75 | Web:S7930 | Bug / Critical | ในหน้า login มี `id` ซ้ำกันสองจุด ทำให้โปรแกรมอ่านหน้าจออ่านหัวข้อผิด | ตั้ง `id` ใหม่ให้หัวข้อที่สอง (`login-linked-title`) และให้กล่อง popup อ้างถึงทั้งสองหัวข้อ |
| 2 | `backend/.../AuthService.java` : 177 | java:S2245 | Vulnerability / Major | ใช้ตัวสุ่มธรรมดา (`Random`) สุ่มเลขต่อท้าย username ของบัญชีที่สมัครผ่าน Google ซึ่งเดาลำดับได้ | เปลี่ยนเป็น `SecureRandom` |
| 3 | `frontend/.../category-page.component.ts` : 378 | typescript:S7773 | Code Smell / Minor | เรียก `parseFloat` แบบฟังก์ชันส่วนกลาง | เปลี่ยนเป็น `Number.parseFloat` |
| 4 | `frontend/.../recommendations.component.ts` : 34 | typescript:S2245 | Vulnerability / Major | สร้างรหัสแชทด้วย `Math.random()` ซึ่งเดาได้ | ใช้ `crypto.randomUUID()` และสำรองด้วย `crypto.getRandomValues()` (ไม่ใช้ `Math.random` อีก) |
| 5 | `backend/.../SpecQuery.java` : 292 | java:S5855 | Bug / Major | regex อ่านระดับกันน้ำ (เช่น IPX7, IP67) มีทางเลือกซ้ำซ้อน ทำให้บางทางเลือกไม่มีวันถูกใช้ | รวมเป็นรูปเดียว `ip[0-6x]?` และเพิ่มเทสต์ยืนยันว่าจับได้เหมือนเดิม |
| 6 | `backend/.../SpecQuery.java` : 351 | java:S8786 | Code Smell / Major | regex ตรวจคำบริบทการ์ดจอทำงานช้าแบบทวีคูณเมื่อข้อความยาว (backtracking) | เปลี่ยนเป็นค้นหาเฉพาะท้ายข้อความด้วย `find()` และ quantifier แบบ possessive; ตรวจผลเทียบกับ regex เดิม 200,000 ข้อความสุ่มแล้วให้ผลตรงกันทั้งหมด |
| 7 | `backend/.../SpecFilter.java` : 90 | java:S5866 | Bug / Major | regex อ่านขนาดจอ (นิ้ว/inch) ตั้งให้ไม่สนตัวพิมพ์เล็ก/ใหญ่แต่ไม่ได้เปิดโหมด Unicode จึงเทียบตัวอักษรนอก ASCII ไม่ถูก | เพิ่ม flag `UNICODE_CASE` |
| 8 | `backend/.../LoginRateLimiter.java` : 200 | java:S2259 | Bug / Major | เครื่องมือเห็นว่าอาจมีค่า `null` ตอนคำนวณเวลาที่ต้องรอ (Retry-After) | จัดโค้ดใหม่ให้หยิบรายการที่ต้องหมดอายุโดยตรง (ตัว constructor บังคับอยู่แล้วว่าค่า limit ≥ 1) และเพิ่มเทสต์ 2 ข้อ |

ระหว่างแก้มี issue ใหม่เกิดขึ้น 1 รายการในไฟล์เทสต์ (`SpecQueryTest`, java:S8786 — ใช้ regex แบบเดิมเป็นตัวเทียบ)
แก้โดยเขียนตัวเทียบเป็นโค้ด Java ธรรมดาแทน regex ทำให้ในการสแกนรอบสุดท้ายไม่มี issue ค้าง

ทุกรายการแก้ที่โค้ดจริง ไม่มีรายการใดถูกปิดด้วยการตั้งสถานะ Safe / Won't fix

# 5. Coverage แยกตามส่วน (หลังแก้)

| ส่วน | Coverage รวม | Line coverage | Branch coverage | บรรทัดที่ต้องครอบคลุม | ยังไม่ครอบคลุม | LOC |
|---|---|---|---|---|---|---|
| Backend (`backend/src/main`) | 85.3% | 91.9% | 74.2% | 4,499 | 366 | 8,954 |
| Frontend (`frontend/src`) | 84.4% | 90.0% | 71.7% | 3,048 | 305 | 11,951 |
| Scraper (`scraper`) | 11.3% | 11.3% | ไม่มีข้อมูล | 1,067 | 946 | 2,340 |
| tools/llm-eval | ไม่วัด (ตั้งค่าให้ยกเว้น) | – | – | – | – | 1,685 |

Coverage รวมทั้งโปรเจกต์ (78.7%) ถูกดึงลงโดย scraper เป็นหลัก ส่วน backend และ frontend อยู่ที่ราว 85%

## ไฟล์ที่ coverage ต่ำที่สุด 10 อันดับ

| อันดับ | ไฟล์ | Coverage | บรรทัดที่ต้องครอบคลุม | ยังไม่ครอบคลุม |
|---|---|---|---|---|
| 1 | `backend/.../dto/PriceRangeResponse.java` | 0.0% | 1 | 1 |
| 2 | `frontend/.../pages/auth-redirect/auth-redirect.component.ts` | 14.3% | 7 | 6 |
| 3 | `backend/.../service/EmailService.java` | 21.1% | 32 | 25 |
| 4 | `frontend/.../guards/auth.guard.ts` | 25.0% | 3 | 2 |
| 5 | `backend/.../storage/CloudinaryAvatarStorage.java` | 29.4% | 22 | 15 |
| 6 | `backend/.../BackendApplication.java` | 33.3% | 3 | 2 |
| 7 | `frontend/.../services/recommend/recommend.service.ts` | 47.4% | 13 | 5 |
| 8 | `frontend/.../services/password-reset/password-reset.service.ts` | 50.0% | 6 | 3 |
| 9 | `backend/.../exception/ProductNotFoundException.java` | 50.0% | 4 | 2 |
| 10 | `frontend/.../components/user-menu/user-menu.component.ts` | 55.6% | 46 | 16 |

ตารางนี้มาจากไฟล์ที่ SonarQube ตอบค่าได้ 201 จาก 206 ไฟล์ ไฟล์ของ scraper 5 ไฟล์
(`backfill_brands.py`, `brand_resolver.py`, `classify.py`, `clean_data.py`, `setup_db.py`) ดึงค่ารายไฟล์ไม่ได้ จึงไม่อยู่ในตาราง
(ภาพรวมของ scraper ดูได้จากตารางด้านบน)

`EmailService` และ `CloudinaryAvatarStorage` ต่ำเพราะเทสต์จำลอง (mock) บริการส่งอีเมลและ Cloudinary แทนการเรียกจริง

# 6. ภาพหน้าจอ SonarQube

**ไม่มีข้อมูล** — หน้าเว็บ SonarQube ต้องเข้าสู่ระบบด้วยบัญชีผู้ใช้ ส่วน token ที่ใช้สแกนเป็น Analysis Token ซึ่งเปิดหน้า Overview และ Measures ไม่ได้
(ระบบพาไปหน้า login) จึงยังไม่มีไฟล์ภาพใน `docs/reports/images/`

วิธีเก็บภาพเพิ่มภายหลัง: เข้า `http://localhost:9000` ด้วยบัญชีผู้ดูแล แล้วบันทึกภาพหน้า
`Overview` ของโปรเจกต์ `auoyoo` และหน้า `Measures > Coverage` เป็น `sonarqube-overview.png` และ `sonarqube-coverage.png` ในโฟลเดอร์ดังกล่าว

# 7. สรุป

**จุดแข็ง**

- Quality Gate ผ่าน ไม่มี Bug, Vulnerability, Security Hotspot หรือ Code Smell ค้างอยู่เลย และทุก rating เป็นระดับ A
- โค้ดใหม่มี coverage 90.7% สูงกว่าเกณฑ์ 80% และแทบไม่มีโค้ดซ้ำ (0.017%)
- Backend และ frontend มี line coverage ราว 90% (91.9% และ 90.0%)
- ทุก issue แก้ที่ต้นเหตุพร้อมเพิ่มเทสต์ ไม่ใช้การปิด issue โดยไม่แก้

**สิ่งที่ควรปรับปรุง**

- Scraper มี coverage เพียง 11.3% (มีเทสต์ 12 ข้อ ครอบคลุมแค่การแยกแบรนด์และจัดหมวด) และไม่ได้รันใน CI
- Branch coverage ของ backend (74.2%) และ frontend (71.7%) ต่ำกว่า line coverage พอสมควร แปลว่ายังมีเงื่อนไขบางทางที่ไม่ได้ทดสอบ
- Duplications ทั้งโปรเจกต์ 3.1% สูงกว่าเกณฑ์ของโค้ดใหม่ (3%) แม้ไม่ทำให้ gate ไม่ผ่านเพราะเกณฑ์ใช้กับโค้ดใหม่เท่านั้น
- CI ยังไม่มีขั้นตอนสแกน SonarQube อัตโนมัติ ปัจจุบันสแกนด้วยมือบนเครื่องผู้พัฒนา
- regex อื่นใน `SpecQuery` ยังใช้เวลาเพิ่มแบบกำลังสองเมื่อข้อความยาวมาก (3,000 ตัวอักษร ≈ 0.4 วินาที) ตอนนี้ปลอดภัยเพราะระบบจำกัดข้อความไม่เกิน 300 ตัวอักษร
