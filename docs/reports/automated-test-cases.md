---
title: "เอกสารกรณีทดสอบอัตโนมัติ (Automated Test Cases)"
subtitle: "โปรเจกต์ Auoyoo"
---

# 1. ภาพรวมการทดสอบอัตโนมัติ

## 1.1 เครื่องมือที่ใช้

| ส่วน | เครื่องมือ | หน้าที่ |
|---|---|---|
| Backend (Java 21, Spring Boot 4.1) | JUnit 5 | ตัวรันเทสต์และ assertion |
| | Mockito (`@MockitoBean`) | จำลองบริการภายนอก: ส่งอีเมล, Cloudinary, Google, Ollama (AI) |
| | Spring Boot Test + MockMvc | ยิง HTTP request เข้า controller จริงพร้อม Spring Security |
| | JaCoCo | วัด code coverage |
| Frontend (Angular 19) | Karma + Jasmine | รันเทสต์ของ component/service ใน Chrome แบบ headless |
| | karma-coverage | วัด code coverage (lcov) |
| Scraper (Python) | unittest | ทดสอบการแยกแบรนด์และการจัดหมวดสินค้า |

## 1.2 ประเภทการทดสอบ

| ประเภท | ส่วน | ลักษณะ |
|---|---|---|
| Unit test | Backend | ทดสอบคลาสเดี่ยว ไม่เปิด Spring และไม่ใช้ฐานข้อมูล (เช่น ตัวอ่านคำถาม, ตัวกรองสเปก, rate limiter) |
| Controller slice test | Backend | MockMvc แบบ standalone ทดสอบ controller โดยไม่เปิดทั้งระบบ |
| Integration test | Backend | `@SpringBootTest` เปิดทั้งระบบ ต่อฐานข้อมูลทดสอบ PostgreSQL ที่แยกไว้ (พอร์ต 55432) และยิง HTTP ผ่าน MockMvc |
| Component / service test | Frontend | สร้าง component จริงใน TestBed ตรวจ DOM, การกดปุ่ม, การเรียก API (ใช้ HTTP testing controller แทนเซิร์ฟเวอร์จริง) |
| Unit test | Scraper | ทดสอบฟังก์ชันจัดหมวดและหาแบรนด์จากชื่อสินค้า |

เทสต์ของ backend มีตัวป้องกัน (test DB guard) ที่ยอมให้ต่อได้เฉพาะฐานข้อมูลทดสอบ `127.0.0.1:55432` เท่านั้น จึงไม่มีทางแตะฐานข้อมูลพัฒนาหรือฐานข้อมูลจริง

## 1.3 วิธีรัน

| ส่วน | คำสั่ง |
|---|---|
| Backend | เปิดฐานข้อมูลทดสอบด้วย `scripts/test-db.ps1 -Action up` แล้วรัน `./mvnw test` ในโฟลเดอร์ `backend` |
| Frontend | `npx ng test --watch=false --browsers=ChromeHeadlessCI` ในโฟลเดอร์ `frontend` |
| Scraper | `python -m unittest discover -v` ในโฟลเดอร์ `scraper` |

## 1.4 การรันใน CI

ไฟล์ `.github/workflows/ci.yml` รันทุกครั้งที่ push และเมื่อเปิด pull request โดยมีงานดังนี้

- `backend-test` — เปิดฐานข้อมูลทดสอบ (ข้อมูลสังเคราะห์) แล้วรัน `mvn test` โดยข้ามเทสต์ใน `backend/ci-skip-tests.txt` และอัปโหลดรายงาน surefire
- `frontend-build` — `ng build --configuration production`
- `frontend-test` — `ng test` ใน ChromeHeadless
- `docker-build` — build image ของ backend และ frontend (ไม่ push)

ถ้าผ่านทั้งหมดบน branch `deploy/docker-cicd` งาน deploy จะ build image ขึ้น GHCR แล้วอัปเดตเซิร์ฟเวอร์
เทสต์ของ scraper ยังไม่อยู่ใน CI

# 2. สรุปผลการทดสอบ

รันเมื่อ 2026-10-31 บนเครื่องผู้พัฒนา ตัวเลขทั้งหมดอ่านจากไฟล์ผลลัพธ์จริง (รายงาน surefire XML, ผล Karma, ผล unittest)
ฝั่ง backend รันแบบเดียวกับ CI คือใช้ฐานข้อมูลทดสอบที่เป็นข้อมูลสังเคราะห์และข้ามรายการใน `ci-skip-tests.txt`

| ส่วน | ประเภท | จำนวนคลาส/ไฟล์ | จำนวนเทสต์ | ผ่าน | ล้มเหลว | ข้าม | เวลา (วินาที) |
|---|---|---|---|---|---|---|---|
| Backend | Unit test | 40 คลาส | 625 | 625 | 0 | 0 | 9.53 |
| Backend | Controller slice | 2 คลาส | 14 | 14 | 0 | 0 | 0.52 |
| Backend | Integration (`@SpringBootTest`) | 26 คลาส | 145 | 134 | 0 | 11 | 38.18 |
| **Backend รวม** | | **68 คลาส** | **784** | **773** | **0** | **11** | **48.24** |
| Frontend | Component / service | 50 ไฟล์ spec | 428 | 428 | 0 | 0 | 2.08 |
| Scraper | Unit test | 2 ไฟล์ | 12 | 12 | 0 | 0 | 0.007 |
| **รวมทั้งหมด** | | | **1,224** | **1,213** | **0** | **11** | |

เวลาเป็นผลรวมเวลารันของเทสต์ที่ตัวรันรายงาน ไม่รวมเวลา compile/build และเวลาเปิด Spring context ครั้งแรก

Line coverage จากรอบเดียวกัน: backend 91.9%, frontend 90.0%, scraper 11.3% (รายละเอียดใน `sonarqube-report.md`)

# 3. กรณีทดสอบโดยละเอียด

ตารางนี้คัดมา 64 กรณีจากเทสต์ทั้งหมด 1,224 ข้อ ให้ครอบคลุมทุกฟีเจอร์หลัก รายการเต็มอยู่ในภาคผนวก
คอลัมน์ "ผลจริง" มาจากผลรันในหัวข้อ 2
ชื่อเทสต์ฝั่ง backend เขียนเป็น `คลาส#เมธอด` ส่วนฝั่ง frontend เขียนเป็น `ชื่อ describe › ข้อความ it`

## 3.1 สมัครสมาชิกและเข้าสู่ระบบ

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-AUTH-01 | สมัครสมาชิก | สมัครสำเร็จ | อีเมล, username, รหัสผ่านถูกกฎ, เลือก Remember me | ได้ access token และ refresh cookie แบบจำการเข้าสู่ระบบ | ผ่าน | `AuthControllerTest#register_success_returnsTokenAndLogsInWithRememberMeCookie` |
| TC-AUTH-02 | สมัครสมาชิก | อีเมลซ้ำ | อีเมลที่มีในระบบแล้ว | HTTP 409 ระบุช่อง email | ผ่าน | `AuthControllerTest#register_duplicateEmail_returns409WithEmailField` |
| TC-AUTH-03 | สมัครสมาชิก | ความยาวรหัสผ่านที่ขอบเขต | รหัสผ่าน 9 และ 72 ตัวอักษร ครบเงื่อนไขความซับซ้อน | สมัครได้ | ผ่าน | `RegisterBoundaryTest#password9And72Chars_areAccepted_whenComplexityIsMet` |
| TC-AUTH-04 | สมัครสมาชิก | รหัสผ่านสั้น/ยาวเกิน | รหัสผ่าน 8 และ 73 ตัวอักษร | ถูกปฏิเสธแม้มีอักขระครบทุกประเภท | ผ่าน | `RegisterBoundaryTest#password8And73Chars_areRejected_evenWithAllCharacterClasses` |
| TC-AUTH-05 | เข้าสู่ระบบ | รหัสผ่านผิด | username ถูก, รหัสผ่านผิด | HTTP 401 ข้อความภาษาไทย ไม่ตั้ง cookie | ผ่าน | `AuthControllerTest#login_wrongPassword_returns401WithThaiMessageAndNoCookie` |
| TC-AUTH-06 | เข้าสู่ระบบ | ไม่บอกว่าบัญชีมีอยู่หรือไม่ | username ที่ไม่มีในระบบ | ได้ข้อความ 401 เหมือนกรณีรหัสผ่านผิดทุกประการ | ผ่าน | `AuthControllerTest#login_unknownUser_returnsSame401Message` |
| TC-AUTH-07 | เข้าสู่ระบบ | เรียก API ที่ต้องล็อกอินโดยไม่มี token | ไม่มี header Authorization | HTTP 401 (ไม่ใช่ 403) | ผ่าน | `AuthControllerTest#protectedEndpoint_withoutToken_returns401NotForbidden` |
| TC-AUTH-08 | หน้า Login | ส่งฟอร์มว่าง | กด Login โดยไม่กรอก | แสดง error ภาษาไทยใต้ช่อง และไม่เรียก API | ผ่าน | `LoginComponent › submit ฟอร์มว่าง -> แสดง error ภาษาไทยใต้ช่อง และไม่เรียก API` |

## 3.2 เข้าสู่ระบบด้วย Google

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-GGL-01 | Google sign-in | ผู้ใช้ใหม่ | code จาก Google (จำลอง) อีเมลยืนยันแล้ว | สร้างบัญชีที่ไม่มีรหัสผ่าน ได้ session และเปิดโปรไฟล์ได้ | ผ่าน | `GoogleSignInControllerTest#newGoogleUser_getsAccountWithoutPassword_sessionLikeNormalLogin_andProfileWorks` |
| TC-GGL-02 | Google sign-in | ผูกกับบัญชีเดิมครั้งแรก | อีเมล Google ตรงกับบัญชีที่มีรหัสผ่าน | ผูกบัญชี ล้างรหัสผ่านเดิม ออกจากระบบทุกเครื่องเดิม และตอบว่าเพิ่งผูก | ผ่าน | `GoogleSignInControllerTest#existingAccountWithSameVerifiedEmail_isLinked_oldPasswordIsCleared_oldSessionsLoggedOut_andResponseSaysLinked` |
| TC-GGL-03 | Google sign-in | อีเมล Google ยังไม่ยืนยัน | email_verified = false | ไม่สร้างและไม่ผูกบัญชี | ผ่าน | `GoogleSignInControllerTest#unverifiedGoogleEmail_isNeverLinkedNorCreated` |
| TC-GGL-04 | Google sign-in | กันการเรียกข้ามเว็บ | ไม่มี header `X-Requested-With` | ถูกปฏิเสธก่อนติดต่อ Google | ผ่าน | `GoogleSignInControllerTest#withoutXRequestedWithHeader_isRejectedBeforeTalkingToGoogle` |
| TC-GGL-05 | ตรวจ ID token | token ของแอปอื่น | ID token ที่ audience เป็น Client ID อื่น (เซ็นด้วยกุญแจทดสอบ) | ถูกปฏิเสธ | ผ่าน | `GoogleSignInVerifierTest#tokenForAnotherClientId_isRejected` |
| TC-GGL-06 | หน้า Login | ผู้ใช้ปิด popup ของ Google | popup ตอบ cancelled | ข้อความภาษาไทย ไม่เรียก backend และกดใหม่ได้ | ผ่าน | `LoginComponent › เข้าสู่ระบบด้วย Google › ผู้ใช้ปิด popup -> ข้อความภาษาไทย ไม่เรียก backend และกดใหม่ได้` |

## 3.3 ลบบัญชี

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-DEL-01 | ลบบัญชี | ลบสำเร็จ | รหัสผ่านถูก + พิมพ์คำยืนยัน | ลบผู้ใช้และข้อมูลทุกตารางที่ผูกกับผู้ใช้ ข้อมูลผู้ใช้อื่นไม่ถูกแตะ | ผ่าน | `AccountDeletionTest#passwordUser_deletesAccountAndEveryRowTiedToIt_andNothingOfOtherUsers` |
| TC-DEL-02 | ลบบัญชี | รหัสผ่านผิดซ้ำ ๆ | รหัสผ่านผิดหลายครั้ง | ไม่ลบอะไร และถูกจำกัดจำนวนครั้ง (429) | ผ่าน | `AccountDeletionTest#wrongPassword_deletesNothing_andRepeatedGuessesAreRateLimited` |
| TC-DEL-03 | ลบบัญชี | token เก่าใช้ไม่ได้ | ใช้ access token และ refresh cookie หลังลบ | ใช้ไม่ได้ทันที | ผ่าน | `AccountDeletionTest#afterDeletion_oldAccessTokenAndRefreshCookieStopWorkingImmediately` |
| TC-DEL-04 | ลบบัญชี | ผู้ดูแลคนสุดท้าย | บัญชี ADMIN ที่เหลือคนเดียว | ลบไม่ได้ | ผ่าน | `AccountDeletionTest#lastAdminCannotBeDeleted` |
| TC-DEL-05 | ลบบัญชี | บัญชี Google ที่ไม่มีรหัสผ่าน | ยืนยันด้วยรหัสทางอีเมล (บริการอีเมลจำลอง) รหัสผิด | รหัสผิดไม่ลบอะไร | ผ่าน | `AccountDeletionTest#googleUserWithoutPassword_confirmsWithEmailCode_wrongCodeDeletesNothing` |
| TC-DEL-06 | หน้าโปรไฟล์ | ปุ่มยืนยันใน dialog | ยังไม่พิมพ์ "ลบบัญชี" หรือไม่กรอกรหัสผ่าน | ปุ่มยืนยันกดได้เมื่อพิมพ์คำครบและกรอกรหัสผ่านแล้วเท่านั้น | ผ่าน | `DeleteAccountComponent › ConfirmDialog ตัวเดิม: อธิบายว่าจะลบอะไร กู้คืนไม่ได้ — ปุ่มยืนยันกดได้เมื่อพิมพ์ "ลบบัญชี" และกรอกรหัสผ่านแล้ว` |

## 3.4 เปลี่ยนรหัสผ่าน / อีเมล / ลืมรหัสผ่าน

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-ACC-01 | เปลี่ยนรหัสผ่าน | ออกจากระบบเครื่องอื่น | เปลี่ยนรหัสผ่านสำเร็จ | เครื่องนี้ยังล็อกอินอยู่ เครื่องอื่นออกจากระบบทันที | ผ่าน | `ProfileControllerTest#passwordChange_keepsThisDevice_andLogsOutEveryOtherDeviceImmediately` |
| TC-ACC-02 | เปลี่ยนรหัสผ่าน | token ที่ออกก่อนเปลี่ยนรหัส | access token เก่า | ถูกปฏิเสธ | ผ่าน | `JwtAuthFilterTest#tokensIssuedBeforeThePasswordChange_areRejected` |
| TC-ACC-03 | เปลี่ยนอีเมล | ขั้นตอนครบ | รหัสผ่าน → อีเมลใหม่ → รหัสยืนยัน | รหัสส่งไปอีเมลใหม่ และแจ้งเตือนอีเมลเดิม | ผ่าน | `ProfileControllerTest#emailChange_fullFlow_codeGoesToNewEmail_andOldEmailIsNotified` |
| TC-ACC-04 | เปลี่ยนอีเมล | รหัสผ่านผิด | รหัสผ่านผิดหลายครั้ง | นับครั้งและจำกัดเมื่อเกิน | ผ่าน | `ProfileControllerTest#emailChange_wrongPassword_isCounted_thenLimited` |
| TC-ACC-05 | ลืมรหัสผ่าน | ขั้นตอนครบ | รหัสยืนยัน → reset token → รหัสผ่านใหม่ | ตั้งรหัสใหม่ได้ และใช้ token ซ้ำไม่ได้ | ผ่าน | `PasswordResetControllerTest#fullFlow_code_resetToken_newPassword_thenTokenCannotBeReused` |
| TC-ACC-06 | ลืมรหัสผ่าน | ไม่บอกว่าอีเมลมีในระบบหรือไม่ | อีเมลที่มีอยู่ และอีเมลที่ไม่มี | ได้คำตอบเหมือนกันทุกประการ | ผ่าน | `PasswordResetControllerTest#existingAndUnknownEmail_getTheExactSameResponse` |

## 3.5 จำกัดจำนวนครั้ง (Rate limit)

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-RATE-01 | Login | ครั้งที่ 6 หลังผิด 5 ครั้ง | username + IP เดิม ผิด 5 ครั้งใน 15 นาที | HTTP 429 พร้อม Retry-After และไม่ตรวจรหัสผ่าน | ผ่าน | `LoginRateLimitMockMvcTest#sixthAttemptAfterFiveFailures_gets429WithRetryAfter_andNeverReachesAuthentication` |
| TC-RATE-02 | Login | ไล่เดาหลายบัญชีจาก IP เดียว | ผิด 30 ครั้งจาก IP เดียวต่างบัญชี | บล็อก IP นั้น | ผ่าน | `LoginRateLimitMockMvcTest#thirtyFailuresAcrossAccountsFromOneIp_blockThatIp` |
| TC-RATE-03 | Login | ปลอม header X-Forwarded-For | ส่ง header ปลอมจาก client | IP ที่นับไม่เปลี่ยน | ผ่าน | `LoginRateLimitMockMvcTest#spoofedForwardedFor_doesNotChangeTheCountedIp` |
| TC-RATE-04 | Login | ครบเวลาแล้วลองใหม่ได้ | ผ่านไป 15 นาที (นาฬิกาจำลอง) | เข้าสู่ระบบได้อีกครั้ง | ผ่าน | `LoginRateLimitMockMvcTest#afterFifteenMinutes_loginCanBeTriedAgain` |
| TC-RATE-05 | แชท AI | โควตาของผู้ไม่ล็อกอิน | guest ถามเกินโควตา | HTTP 429 + Retry-After ส่วนผู้ใช้ที่ล็อกอินมีโควตาแยก | ผ่าน | `RecommendationRateLimitTest#guestOverLimit_gets429WithRetryAfter_whileLoggedInUserHasOwnQuota` |

## 3.6 ค้นหาและกรองตามสเปก

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-SRCH-01 | อ่านสเปกจากคำถาม | "เกิน" | "ขอดูโน๊ตบุ๊ค RAM เกิน 16" | เงื่อนไขเป็น RAM มากกว่า 16 GB (ไม่รวม 16) | ผ่าน | `SpecQueryTest#ramMoreThan16_isStrictlyGreater` |
| TC-SRCH-02 | อ่านสเปกจากคำถาม | แปลงหน่วย | "ssd 1tb" | เก็บเป็น GB และแสดง "ความจุ SSD อย่างน้อย 1 TB" | ผ่าน | `SpecQueryTest#storageInTb_isConvertedToGb` |
| TC-SRCH-03 | อ่านสเปกจากคำถาม | GB หลังชื่อการ์ดจอ | "โน้ตบุ๊ค rtx 4060 8gb" | ได้เงื่อนไข GPU และ VRAM (ไม่ใช่ RAM) | ผ่าน | `SpecQueryTest#gbAfterGraphicsCard_isVramNotRam` |
| TC-SRCH-04 | อ่านสเปกจากคำถาม | ข้อความยาวผิดปกติ | ข้อความโจมตี 300 และ 3,000 ตัวอักษร | ประมวลผลเสร็จภายในเวลาที่กำหนด | ผ่าน | `SpecQueryTest#adversarialMessages_atAndBeyondTheLengthLimit_finishQuickly` |
| TC-SRCH-05 | กรองสินค้า | หลายเงื่อนไขพร้อมกัน | "โน้ตบุ๊ค ram 16 ขึ้นไป rtx 5060 oled" | เหลือเฉพาะสินค้าที่ตรงทุกเงื่อนไข | ผ่าน | `SpecFilterTest#severalSpecs_mustAllMatch` |
| TC-SRCH-06 | กรองสินค้า | สเปกที่หมวดนี้ไม่มี | "โน้ตบุ๊ค dpi 16000" | ไม่ใช้ DPI กรอง (ผลไม่ว่าง) และแจ้งว่าหมวดนี้กรอง DPI ไม่ได้ | ผ่าน | `SpecFilterTest#specThatNoProductCanBeRead_isReportedInsteadOfEmptyingTheResult` |

## 3.7 แชท AI แนะนำสินค้า

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-AI-01 | ถาม AI | ข้อความยาวเกิน | 301 ตัวอักษรขึ้นไป | HTTP 400 ข้อความภาษาไทย | ผ่าน | `RecommendationControllerTest#query_messageOver300Chars_returns400WithThaiMessage` |
| TC-AI-02 | ถาม AI | ข้อความยาวพอดีขีดจำกัด | 300 ตัวอักษร | รับคำถาม | ผ่าน | `RecommendationControllerTest#query_messageOf300Chars_isAccepted` |
| TC-AI-03 | ถาม AI | AI (Ollama) ล่ม | จำลอง Ollama ต่อไม่ได้ | ยังแนะนำสินค้าได้ ใช้คำอธิบายจากแม่แบบแทน | ผ่าน | `RecommendationControllerTest#ollamaDown_stillRecommends_withTemplatedNarration` |
| TC-AI-04 | ถาม AI | context ปลอมจาก client | ส่งหมวดสินค้าปลอมใน context | ระบบไม่เชื่อค่าที่ปลอม | ผ่าน | `RecommendationControllerTest#query_forgedContextCategory_isIgnored` |
| TC-AI-05 | ประวัติแชท | ผู้ไม่ล็อกอิน | guest ถาม AI | ไม่บันทึกประวัติ | ผ่าน | `UserActivityChatTest#guest_isNeverRecorded` |
| TC-AI-06 | หน้าแชท | guest ใช้โควตาหมด | โควตาเหลือ 0 | ช่องพิมพ์ ปุ่มส่ง และปุ่มแนะนำอัตโนมัติกดไม่ได้ พร้อมชวนเข้าสู่ระบบ | ผ่าน | `AiChatPanelComponent › guest หมดโควตา: ช่องพิมพ์ ปุ่มส่ง และปุ่มแนะนำอัตโนมัติกดไม่ได้ พร้อมข้อความให้เข้าสู่ระบบ` |
| TC-AI-07 | ค้นหาจาก navbar | กด Enter | พิมพ์คำค้นแล้วกด Enter | ไปหน้าแชท คำค้นเป็นข้อความผู้ใช้ AI เริ่มตอบ และล้างช่องค้นหา | ผ่าน | `Navbar search -> AI chat › Enter ในช่องค้นหา -> ไปหน้าแชท คำค้นขึ้นเป็นข้อความผู้ใช้ AI เริ่มตอบทันที และล้างช่องค้นหา` |

## 3.8 รายการโปรด

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-FAV-01 | รายการโปรด | บันทึกซ้ำ | เพิ่มสินค้าเดิมสองครั้ง | เก็บแถวเดียว | ผ่าน | `FavoriteOwnershipTest#addingTheSameProductTwice_keepsOneRow` |
| TC-FAV-02 | รายการโปรด | สิทธิ์ของเจ้าของ | ผู้ใช้ B เปิด/ลบรายการของผู้ใช้ A | ทำไม่ได้ | ผ่าน | `FavoriteOwnershipTest#userB_cannotSeeOrRemoveFavoritesOfUserA` |
| TC-FAV-03 | หน้ารายการโปรด | ลบแล้วเลิกทำ | กดลบ แล้วกดเลิกทำภายใน 5 วินาที | จำนวนลดทันที และกลับมาพร้อมเวลาบันทึกเดิม | ผ่าน | `FavoritesComponent › ลบ -> ตัวเลขลดทันที การ์ดค่อย ๆ หายไป มีแถบเลิกทำ 5 วิ; เลิกทำ -> กลับมาพร้อมเวลาบันทึกเดิม` |

## 3.9 ประวัติการใช้งาน

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-HIS-01 | ประวัติ | ต้องล็อกอิน | เรียกทุก endpoint ของประวัติโดยไม่มี token | ถูกปฏิเสธทั้งหมด | ผ่าน | `HistoryControllerTest#everyEndpointRequiresLogin` |
| TC-HIS-02 | ประวัติ | เห็นเฉพาะของตัวเอง | ผู้ใช้สองคน | เห็นและลบได้เฉพาะของตัวเอง | ผ่าน | `HistoryControllerTest#usersSeeAndDeleteOnlyTheirOwnHistory` |
| TC-HIS-03 | ประวัติ | บันทึกการเข้าชมสินค้า | เปิดสินค้าเดิมซ้ำภายใน 30 นาที | บันทึกชื่อ หมวด ราคา และนับครั้งเดียว | ผ่าน | `HistoryControllerTest#productView_isRecordedWithNameCategoryPrice_andOncePer30Minutes` |
| TC-HIS-04 | หน้าประวัติ | ลบทั้งหมด | กดลบทั้งหมด แล้วยกเลิก / ยืนยัน | ยกเลิกไม่ลบ ยืนยันแล้วรายการและกราฟว่าง | ผ่าน | `HistoryComponent › ลบทั้งหมดต้องยืนยันก่อน: ยกเลิกไม่ลบ / ยืนยันแล้วรายการและกราฟว่าง` |

## 3.10 เปรียบเทียบสินค้า

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-CMP-01 | ตารางเปรียบเทียบ | สินค้าเกินจำนวน | ส่ง id เกินที่กำหนด | HTTP 400 | ผ่าน | `CompareEndpointsTest#table_tooManyIds_400` |
| TC-CMP-02 | ตารางเปรียบเทียบ | id ซ้ำ | id ซ้ำและเกินจำนวน | ตัดตัวซ้ำและจำกัดจำนวน | ผ่าน | `CompareServiceTest#normalizeIds_dedupeAndLimit` |
| TC-CMP-03 | ตารางเปรียบเทียบ | สินค้าต่างประเภท | เมาส์กับการ์ดจอ | ระบุว่าไม่ใช่สินค้าประเภทเดียวกัน | ผ่าน | `CompareServiceTest#differentKinds_notSameKind` |
| TC-CMP-04 | แถบเปรียบเทียบ | ปุ่มเปรียบเทียบ | มีสินค้า 1 และ 2 ชิ้น | กดได้เมื่อมีอย่างน้อย 2 ชิ้น แล้วไปหน้าเปรียบเทียบ | ผ่าน | `CompareBarComponent › ปุ่มเปรียบเทียบกดได้เมื่อมีอย่างน้อย 2 ชิ้น แล้วไปหน้าเปรียบเทียบ` |
| TC-CMP-05 | หน้าเปรียบเทียบ | AI วิเคราะห์ไม่สำเร็จ | API วิเคราะห์ตอบ error | แสดง "วิเคราะห์ไม่สำเร็จ" ตารางยังอยู่ และลองใหม่ได้ | ผ่าน | `ComparePageComponent (/recommendations?ids=) › AI ล้ม: "วิเคราะห์ไม่สำเร็จ" + ลองใหม่ (ตารางยังอยู่) — ลองใหม่สำเร็จแสดงผล` |

## 3.11 หน้าแรกและหมวดหมู่

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-CAT-01 | หน้าแรก | ลูกศรแถวหมวดหมู่ | เลื่อนอยู่ต้นแถว / ท้ายแถว | ต้นแถวซ่อนลูกศรซ้าย ท้ายแถวซ่อนลูกศรขวา | ผ่าน | `HomeComponent › แถวหมวดหมู่เลื่อนแนวนอน › ต้นแถว: ซ่อนลูกศรซ้าย แสดงลูกศรขวา; ท้ายแถว: กลับกัน` |
| TC-CAT-02 | หน้าหมวดหมู่ | URL ภาษาไทย | เปิด `/category/โน้ตบุ๊ค` | เปลี่ยนเป็น `/category/notebook` | ผ่าน | `CategoryPageComponent › /category/โน้ตบุ๊ค -> /category/notebook` |
| TC-CAT-03 | หน้าหมวดหมู่ | ตัวกรองอยู่ใน URL | เปิดลิงก์ที่มีแบรนด์/ราคา/หน้า | รีเฟรชหรือแชร์ลิงก์แล้วได้ผลเดิม | ผ่าน | `CategoryPageComponent › ตัวกรองทั้งหมดอ่านจาก URL (รีเฟรช/แชร์ลิงก์แล้วได้ผลเดิม)` |
| TC-CAT-04 | API สินค้า | ลบสินค้าโดยผู้ใช้ทั่วไป | DELETE ด้วย token สิทธิ์ USER | HTTP 403 และไม่มีสินค้าถูกลบ | ผ่าน | `ProductDeleteAuthorizationTest#userRole_returns403_andDeletesNothing` |

## 3.12 เมนูและออกจากระบบ

| รหัส | ฟีเจอร์ | กรณีทดสอบ | ข้อมูลเข้า / เงื่อนไข | ผลที่คาดหวัง | ผลจริง | ชื่อเทสต์ในโค้ด |
|---|---|---|---|---|---|---|
| TC-MENU-01 | เมนูด้านข้าง | ผู้ใช้ล็อกอินแล้ว | เปิดเมนู ☰ | มีโปรไฟล์ ประวัติ และปุ่มออกจากระบบต่อท้ายเมนูหลัก | ผ่าน | `DrawerMenuComponent › เมนูบัญชีในแผง › ล็อกอินแล้ว -> โปรไฟล์ / ประวัติ (ลิงก์) + ออกจากระบบ (ปุ่ม) ต่อท้ายเมนูหลัก` |
| TC-MENU-02 | ออกจากระบบ | ยืนยันก่อนออก | กดออกจากระบบในเมนู | ปิดเมนู แสดง popup ยืนยัน (ยังไม่ออก) และโฟกัสปุ่มยกเลิก | ผ่าน | `DrawerMenuComponent › ยืนยันก่อนออกจากระบบ › กดออกจากระบบ -> ปิดแผงก่อน แล้วแสดง popup ยืนยัน (ยังไม่ออก) โฟกัสปุ่มยกเลิก` |
| TC-MENU-03 | ออกจากระบบ | กดยกเลิก | กดยกเลิกใน popup | ยังล็อกอินอยู่ และโฟกัสกลับปุ่มผู้ใช้ | ผ่าน | `UserMenuComponent: ยืนยันก่อนออกจากระบบ › กดยกเลิก -> ยังล็อกอินอยู่ (ไม่เรียก logout) และโฟกัสกลับปุ่มผู้ใช้` |
| TC-MENU-04 | ออกจากระบบ | ฝั่งเซิร์ฟเวอร์ | เรียก logout | ยกเลิก refresh token ที่เซิร์ฟเวอร์และล้าง cookie | ผ่าน | `AuthControllerTest#logout_revokesRefreshTokenServerSideAndClearsCookie` |

# 4. เทสต์ที่ถูกข้าม

## 4.1 ข้ามใน CI ตามรายการ `backend/ci-skip-tests.txt` (16 รายการ)

CI เปิดฐานข้อมูลทดสอบด้วยข้อมูลสังเคราะห์ (สินค้า 5 ชิ้น หมวด mouse / keyboard / speaker)
เทสต์กลุ่มนี้ต้องใช้ข้อมูลสินค้าจริง เช่น หมวด/เมนูภาษาไทย แบรนด์จริง จำนวนสินค้าและช่วงราคาจริง ซึ่งไม่อยู่ใน repository
จึงถูกตัดออกจากคำสั่ง `mvn test` ของ CI และไม่ปรากฏในผลรวมหัวข้อ 2 (ยังรันได้ในเครื่องเมื่อเปิดฐานข้อมูลทดสอบแบบมีข้อมูลจริง)

| คลาส | จำนวนรายการ | เมธอด |
|---|---|---|
| BrandFilterTest | 2 | `brandGalax_findsJibProductsWhoseStoreBrandIsUnknown`, `sidebarBrands_countDisplayBrand_andMatchTheFilter` |
| CategoryCatalogTest | 3 | `paging_nineItemsPerPage_andPagesDoNotOverlap`, `tree_listsEachDbCategory_withItsOwnSlugAndIcon_andHidesCategoriesWithoutProducts`, `priceRange_filtersAndBoundsAreTheRealMinAndMaxOfTheCategory` |
| CompareEndpointsTest | 1 | `table_isPublic_andNeedsNoAi` |
| HistoryControllerTest | 2 | `aiSearch_whileLoggedIn_isRecordedWithCategoryAndBudget_andNotDuplicatedWithinAMinute`, `summary_keepsHeadphonesAndSpeakersSeparate_withMenuLabels` |
| RecategorizedHeadphonesTest | 1 | `gamingHeadphoneUnder1500_ranksGamingFirst_andMovedHeadsetsAreCandidates` |
| RecommendationControllerTest | 5 | `query_brandAndBudgetWithoutCategory_isUnderstoodAndCallsLlm`, `query_followUpWithContext_staysInHeadphoneWithinBudget`, `query_personaFollowUp_keepsNotebook_andCarriesPersonaInCriteria`, `query_twoBrands_asksWhichBrand`, `recommendQueriesSkipExcludedProducts_butBrowseStillShowsThem` |
| SampleQuestionsRankingTest | 1 (ทั้งคลาส) | ทุกเมธอดในคลาส |
| SeoControllerTest | 1 | `sitemapXml_listsHomeCategoriesAndEveryProduct_withLastmodFromScrapeDate` |

## 4.2 ข้ามด้วยเงื่อนไขในเทสต์เอง (11 ข้อ — อยู่ในคอลัมน์ "ข้าม" ของหัวข้อ 2)

เทสต์กลุ่มนี้ตรวจก่อนว่าในฐานข้อมูลมีข้อมูลที่ต้องใช้หรือไม่ (`assumeThat`) ถ้าไม่มี JUnit จะบันทึกว่า "ข้าม" แทน "ล้มเหลว"
กับข้อมูลสังเคราะห์ของ CI จึงถูกข้าม เพราะไม่มีข้อมูลที่ต้องการ เช่น สินค้าที่ไม่มีราคา แบรนด์ Unknown หรือโน้ตบุ๊กที่มีสเปก SSD

| คลาส | เมธอด | ข้อมูลที่ต้องมี |
|---|---|---|
| CategoryCatalogTest | `brands_areSortedByProductCount_withUnknownLast` | แบรนด์ "Unknown" ในหมวด |
| CategoryCatalogTest | `multipleBrands_matchIgnoringCase` | มีแบรนด์ในหมวด |
| FavoriteControllerTest | `savedAtInTheFuture_isIgnored` | โน้ตบุ๊กที่มีสเปก SSD |
| FavoriteControllerTest | `undoAfterRemove_restoresTheOriginalSavedTime` | โน้ตบุ๊กที่มีสเปก SSD |
| FavoriteControllerTest | `favorites_includeSavedAtAndSpecHighlights` | โน้ตบุ๊กที่มีสเปก SSD |
| RecommendationControllerTest | `query_budgetTierAndQuantity_usesRealPercentileAndSortsCheapestFirst` | หูฟังที่มีราคา |
| RecommendationControllerTest | `recommendQueriesSkipProductsWithoutPrice_butBrowseStillShowsThem` | สินค้าที่ไม่มีราคา |
| RecommendationControllerTest | `query_maxQuantity_returns10ProductsAndNarrationBudgetCoversThem` | สินค้าในหมวดมากพอ |
| RecommendationControllerTest | `query_brandWithoutThatCategory_explainsWhereTheBrandIs` | สินค้าแบรนด์ JBL |
| ProductServiceSortTest | `sortByPriceDesc_putsProductsWithoutPriceLast` | สินค้ามีราคาและไม่มีราคาในหมวดเดียวกัน |
| ProductServiceSortTest | `sortByPriceAsc_alsoKeepsProductsWithoutPriceLast` | สินค้ามีราคาและไม่มีราคาในหมวดเดียวกัน |

# 5. ข้อจำกัดของการทดสอบ

- **ไม่มีการทดสอบแบบ end-to-end อัตโนมัติ** — ไม่มีเทสต์ที่เปิดเบราว์เซอร์จริงคุยกับ backend จริงในรอบเดียว
  (frontend ทดสอบกับ HTTP จำลอง ส่วน backend ทดสอบผ่าน MockMvc)
- **บริการภายนอกถูกจำลอง (mock)** ไม่ได้เรียกของจริงในเทสต์
  - Google sign-in: ฝั่ง controller จำลองตัวตรวจ token ฝั่งตัวตรวจใช้ token ที่เซ็นด้วยกุญแจทดสอบที่สร้างในเทสต์
  - การส่งอีเมล (`EmailService`) — จึงไม่ได้ทดสอบว่าอีเมลถึงผู้รับจริง
  - Cloudinary (`AvatarStorage`) สำหรับรูปโปรไฟล์
  - Ollama (โมเดล AI) — เทสต์ตรวจการทำงานเมื่อ AI ตอบ, ช้า, หรือล่ม แต่ไม่ได้วัดคุณภาพคำตอบจริง
- **ข้อมูลทดสอบใน CI เป็นข้อมูลสังเคราะห์** จึงมี 16 รายการที่ CI ข้าม และ 11 ข้อที่ข้ามด้วยเงื่อนไข (หัวข้อ 4)
- **Scraper มีเทสต์น้อย** (12 ข้อ, coverage 11.3%) และไม่ได้รันใน CI ส่วนที่ดึงข้อมูลจากเว็บร้านค้าไม่มีเทสต์
- **คลาส `Guard*IT` 4 คลาส** (ตรวจตัวป้องกันฐานข้อมูลทดสอบแบบ integration) ไม่อยู่ในรูปแบบชื่อที่ `mvn test` เลือก จึงไม่ได้ถูกรัน
- ไม่มีการทดสอบประสิทธิภาพ (load test) และการทดสอบความปลอดภัยอัตโนมัติใน CI

# ภาคผนวก — ผลการทดสอบทุกข้อ

ไฟล์ `docs/reports/all-test-results.csv` สร้างอัตโนมัติจากไฟล์ผลลัพธ์จริงของรอบเดียวกับหัวข้อ 2 มี 1,224 แถว คอลัมน์ดังนี้

| คอลัมน์ | ความหมาย |
|---|---|
| `part` | backend / frontend / scraper |
| `class_or_suite` | ชื่อคลาส (backend, scraper) หรือชื่อ describe (frontend) |
| `test_name` | ชื่อเมธอดหรือข้อความ it |
| `result` | PASSED / FAILED / SKIPPED |
| `time_seconds` | เวลาที่ใช้ (scraper ไม่มีเวลารายข้อ) |

ไฟล์บันทึกเป็น UTF-8 (มี BOM) เปิดใน Excel แล้วภาษาไทยแสดงถูกต้อง
