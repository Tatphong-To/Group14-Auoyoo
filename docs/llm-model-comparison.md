# เทียบโมเดล LLM สำหรับ AI แนะนำสินค้า: qwen2.5:7b vs qwen3.5:9b

ทดสอบวันที่ 2026-09-27 บน branch `integrate/tatphong-llm` (ต่อจาก commit `ef5c243`)

ทดสอบ 2 รอบ:
- **รอบที่ 2 (ล่าสุด):** หลังตัดแบรนด์ "Unknown" ออกจาก prompt และเพิ่มกฎห้ามแต่งข้อมูลใน system prompt, รันคำถามละ **3 ครั้ง**
- **รอบที่ 1:** ก่อนแก้ prompt, รันคำถามละ 1 ครั้ง (อยู่ถัดลงไป)

## รอบที่ 2: หลังแก้ prompt (3 ครั้งต่อคำถาม)

### สิ่งที่แก้ก่อนรันรอบนี้

1. **แบรนด์ "Unknown" ไม่ถูกส่งเข้า prompt แล้ว** — scraper ใส่ "Unknown" ให้สินค้าที่ไม่รู้แบรนด์ 4,747 จาก 8,386 รายการ (57%) ใน DB ไม่มีแบรนด์ที่เป็น null หรือว่าง
   `LlmProductFact.from()` แปลง "Unknown" (และ null/ว่าง) เป็น null และ `@JsonInclude(NON_NULL)` ทำให้ฟิลด์ `brand` ไม่อยู่ใน JSON เลย
   ข้อความ fallback ที่โค้ดสร้างเองก็ไม่เขียน "ไม่ระบุแบรนด์" แล้ว
2. **เพิ่มกฎใน system prompt** (`LlmNarrationService.SYSTEM_PROMPT`):
   - ห้ามพูดถึงการรับประกัน (ประกันศูนย์ / ประกันศูนย์ไทย / ประกันร้าน) เว้นแต่ข้อมูลระบุไว้ และเขียนตามที่ระบุเท่านั้น
   - ห้ามใช้คำโฆษณา/คำบรรยายคุณภาพที่ไม่มีในข้อมูล เช่น "เสียงชัดเจน" "คุณภาพดีเยี่ยม" "คุ้มค่า" "ทนทาน"
   - สินค้าที่ไม่มีฟิลด์ brand ให้ข้ามเรื่องแบรนด์ไปเลย

### ผลต่อรอบ

ทั้งสองโมเดลใช้โค้ดชุดเดียวกัน (`think: false`) สลับโมเดลด้วย env `OLLAMA_MODEL` สินค้าที่ส่งให้ LLM เหมือนกันทุกรอบทุกโมเดล
ทุก request ได้ HTTP 200 จำนวนสินค้าตรงที่ขอ ไม่มี log WARN/ERROR (รวมถึงไม่มีคำตอบถูกตัดที่ `num_predict`)

"พบข้อมูลแต่งเติม" = มีข้อมูลที่ไม่อยู่ในรายการสินค้าที่ส่งไป ตัดสินจากการอ่านเทียบกับสเปกทีละรายการ (การตรวจอัตโนมัติจับ "ฟรี" และ "2.4GHz" ด้านล่างไม่ได้ และแจ้งผิดว่าเลขลำดับข้อ 2, 3 เป็นตัวเลขแต่ง)

| # | คำถาม | โมเดล | เวลา (วิ) รอบ 1 / 2 / 3 | ความยาว (ตัวอักษร) | ข้อความเหมือนกันทั้ง 3 รอบ | พบข้อมูลแต่งเติม รอบ 1 / 2 / 3 |
|---|---|---|---|---|---|---|
| 1 | หูฟังราคานักศึกษา 3 ชิ้น | qwen2.5:7b | 7.4 / 6.3 / 6.3 | 652 / 644 / 644 | ไม่ (2 แบบ) | N / N / N |
| 1 | | qwen3.5:9b | 4.3 / 3.8 / 3.7 | 571 ×3 | ใช่ | N / N / N |
| 2 | ขอเมาส์ 10 ชิ้น | qwen2.5:7b | 12.9 / 13.5 / 12.7 | 1,291 ×3 | ใช่ | **Y / Y / Y** — เติม "2.4GHz" ให้ NMB032 BLACK |
| 2 | | qwen3.5:9b | 10.0 / 10.2 / 10.1 | 1,338 ×3 | ใช่ | N / N / N |
| 3 | โน้ตบุ๊คพรีเมียม | qwen2.5:7b | 12.8 / 13.3 / 12.1 | 1,351 / 1,366 / 1,366 | ไม่ (2 แบบ) | **Y / Y / Y** — "Office ... ฟรี" |
| 3 | | qwen3.5:9b | 13.6 / 13.0 / 13.0 | 1,701 ×3 | ใช่ | N / N / N |
| 4 | อยากได้ asus งบ 20000 | ทั้งสอง | 0.0 | 0 | ใช่ | — (parser ไม่รู้หมวด ไม่เรียก LLM) |
| 5 | หูฟังราคาไม่เกิน 10 บาท | qwen2.5:7b | 2.1 / 2.2 / 2.0 | 213 ×3 | ใช่ | N / N / N |
| 5 | | qwen3.5:9b | 0.7 / 0.7 / 0.7 | 76 ×3 | ใช่ | N / N / N |

**รวม (12 คำตอบที่เรียก LLM ต่อโมเดล):** qwen2.5:7b พบข้อมูลแต่ง **6/12** · qwen3.5:9b พบ **0/12**

### ผลของการแก้ prompt

| ปัญหาเดิม (รอบที่ 1) | qwen2.5:7b หลังแก้ | qwen3.5:9b หลังแก้ |
|---|---|---|
| "แบรนด์ Unknown" / "แบรนด์: ไม่ระบุ" | หายแล้ว (ไม่มีบรรทัดแบรนด์ของสินค้านั้น) | หายแล้ว |
| "มีประกันศูนย์ไทย" | ไม่เคยเป็น | **หายแล้ว** — เขียน "รับประกัน 1 ปี" ตามสเปก |
| "ให้เสียงชัดเจน" กับ QPLUS (สเปกไม่มี) | ไม่เคยเป็น | **หายแล้ว** — "เสียงชัดเจน" เหลือเฉพาะ NUBWO ที่สเปกมี "Clear stereo sound" |
| แบตเตอรี่ AA (สเปก AAA) | ถูกทั้ง 3 รอบ (AAA) | ถูกทั้ง 3 รอบ |
| ไม่บอกราคาโน้ตบุ๊ก | **ยังไม่บอกราคาทั้ง 5 รายการ ทั้ง 3 รอบ** | บอกครบ |
| เติม "2.4GHz" ให้ NMB032 BLACK | **ยังเติม ทั้ง 3 รอบ** | ไม่เติม |
| คำโฆษณาใหม่ที่ไม่มีในสเปก | **"Office ... ฟรี" ทั้ง 3 รอบ** (สเปกเขียนแค่ "Office 2024 + MS 365 Basic (1Y)") | ไม่พบ |

ข้อสังเกตเล็ก ๆ ที่ไม่นับเป็นการแต่งข้อมูล:
- qwen3.5 เรียก QPLUS ว่า "หูฟังอินเอียร์" แต่สเปกเขียน "Earbud" (คนละแบบกันเล็กน้อย) และไม่พูดถึง Impedance 32 ohm
- qwen2.5 ยังแปล Impedance เป็น "ขวางต้านทาน", เรียก SSD ว่า "ฮาร์ดดิสก์", รอบ 1 ของข้อ 1 นับจำนวนสินค้าเอง ("มีสินค้า 3 รายการ") ซึ่งผิดกฎใน prompt และข้อ 5 ใช้ "ค่ะ" ขณะที่คำตอบอื่นไม่มีคำลงท้าย

### ความเสถียรข้ามรอบ

- **qwen3.5:9b:** ข้อความเหมือนกันทุกตัวอักษรทั้ง 3 รอบ ทุกคำถาม
- **qwen2.5:7b:** ข้อ 1 และข้อ 3 ได้ 2 แบบ (รอบ 1 ต่างจากรอบ 2–3) ต่างกันแค่ถ้อยคำ แต่ปัญหาเดิม (ไม่บอกราคา, "ฟรี", 2.4GHz) เกิดทุกรอบ
- qwen2.5 **ไม่คงที่ข้ามการเปิด backend แต่ละครั้ง**: คำถาม "ขอเมาส์ 10 ชิ้น" ครั้งแรก (ตอนทดสอบ commit `ef5c243`) เขียน AAA ถูก → รอบที่ 1 ของการเทียบเขียน AA ผิด → รอบที่ 2 นี้ AAA ถูกทั้ง 3 ครั้ง
  ภายในการเปิด backend ครั้งเดียวกันผลนิ่ง แต่พอโหลดโมเดลใหม่ผลเปลี่ยนได้ แม้ temperature 0

### สรุปรอบที่ 2

**แนะนำ qwen3.5:9b + `think: false`**: ไม่พบข้อมูลแต่งเลย (0/12 เทียบกับ 6/12), บอกราคาครบ, คำตอบเหมือนกันทุกรอบ และเร็วกว่าหรือพอ ๆ กันทุกข้อ (ข้อ 3 ช้ากว่า 0.5 วิ แต่ยาวกว่าเพราะมีราคาครบ)
ข้อแลกคือใช้หน่วยความจำมากกว่า (6.6 GB เทียบกับ 4.7 GB)

ข้อจำกัด: 4 คำถามที่เรียก LLM × 3 รอบ ยังเป็นตัวอย่างเล็ก และ temperature 0 ทำให้ 3 รอบในการเปิด backend ครั้งเดียวกันแทบไม่ต่างกัน ความแปรปรวนจริงเห็นชัดกว่าตอนเปิด backend ใหม่ (ดู AA/AAA ของ qwen2.5)

## รอบที่ 1 (ก่อนแก้ prompt, 1 ครั้งต่อคำถาม): สรุป

| | qwen2.5:7b | qwen3.5:9b (`think: false`) |
|---|---|---|
| ความเร็ว | ใกล้เคียงกัน | ใกล้เคียงกัน (เร็วกว่าเล็กน้อยทุกข้อ) |
| ความถูกต้องของตัวเลข/สเปก | ผิด 2 จุดที่มีผลต่อผู้ซื้อ (แบตเตอรี่ AA แทน AAA ×4 รายการ, ข้อ 3 ไม่บอกราคาเลย) | ตัวเลขและสเปกถูกครบทุกข้อ |
| แต่งข้อมูลที่ไม่มีใน candidate | มีเล็กน้อย (เติม "2.4GHz" ให้เมาส์ที่ spec ไม่ได้ระบุ) | มี 2 จุดในข้อ 1 ("ประกันศูนย์ไทย", "ให้เสียงชัดเจน") |
| อ่านง่าย | จัดเป็นหัวข้อย่อย (แบรนด์ / ราคา / คุณสมบัติ) สแกนง่ายกว่า | เป็นย่อหน้ายาวต่อรายการ ภาษาลื่นกว่าแต่คัดลอก spec ภาษาอังกฤษมาตรง ๆ เยอะ |
| หน่วยความจำ (ขนาดไฟล์โมเดล) | 4.7 GB | 6.6 GB |
| ต้องแก้โค้ดเพิ่ม | ไม่ต้อง | ต้องส่ง `think: false` (ไม่งั้นตอบ 503 ทุกครั้ง) |

**คำแนะนำ:** ใช้ **qwen3.5:9b + `think: false`** ต่อ เพราะตัวเลขและสเปกถูกกว่า (ราคาครบ, AAA ถูก) และเร็วพอ ๆ กัน
แต่ต้องแก้ system prompt รอบหน้าให้ห้ามเติมคำโฆษณา/เงื่อนไขประกันที่ไม่มีในข้อมูล เพราะ qwen3.5 ยังแต่ง "ประกันศูนย์ไทย" ขึ้นมาเอง

> ข้อจำกัดของผลนี้: รันคำถามละ 1 ครั้ง, 5 คำถาม, temperature 0 — ขนาดตัวอย่างเล็ก
> และ qwen2.5 ไม่คงที่ข้ามรอบ: รอบก่อนหน้า (commit `ef5c243`) คำถาม "ขอเมาส์ 10 ชิ้น" เขียน "2 x AAA" ถูก แต่รอบนี้เขียน AA ผิด

## ขั้นเตรียมที่จำเป็น: ปิดโหมดคิด (`think`)

qwen3.5:9b เปิดโหมดคิดเป็นค่าเริ่มต้น แต่เดิม `OllamaClient` ไม่ได้ส่งพารามิเตอร์ `think` เลย ผลคือทุกคำถามที่เรียก LLM ตอบ **503 "บริการ AI ไม่พร้อมใช้งาน"** หลังรอ ~45 วินาที

ยิงตรงเข้า Ollama ด้วยค่าเดียวกับ backend (temperature 0, num_predict 2400):

| | เวลา | done_reason | โทเคนที่ใช้ | ส่วนที่คิด (ตัวอักษร) | คำตอบ (ตัวอักษร) |
|---|---|---|---|---|---|
| ไม่ส่ง `think` | 47.8 วิ | `length` | 2400 (เต็มเพดาน) | 8,735 | **0** |
| `think: false` | 6.1 วิ | `stop` | 213 | 0 | 661 |

โมเดลใช้โทเคนทั้งหมดไปกับการคิด คำตอบจึงว่าง → `OllamaClient` โยน `LlmUnavailableException` → 503

แก้โดยเพิ่ม property `llm.think=${OLLAMA_THINK:false}` และส่ง `"think"` ไปใน request ทุกครั้ง
qwen2.5:7b รับ `think: false` ได้ปกติ (HTTP 200) จึงไม่ต้องมีเงื่อนไขแยกตามชื่อโมเดล

## ผลต่อคำถาม (รอบที่ 1)

ทั้งสองโมเดลรันผ่าน backend จริง (`POST /api/recommend/query`) โดยโหลดโมเดลเข้าหน่วยความจำไว้ก่อน เวลาจึงไม่รวมการโหลดโมเดล
สินค้าที่ส่งให้ LLM (candidate) ของทั้งสองรอบเป็นชุดเดียวกันทุกข้อ

| # | คำถาม | qwen2.5:7b | qwen3.5:9b (`think: false`) |
|---|---|---|---|
| 1 | หูฟังราคานักศึกษา 3 ชิ้น | 200 · 6.5 วิ · 3 ชิ้น · 656 ตัวอักษร | 200 · **4.2 วิ** · 3 ชิ้น · 620 ตัวอักษร |
| 2 | ขอเมาส์ 10 ชิ้น | 200 · 10.5 วิ · 10 ชิ้น · 1,224 ตัวอักษร | 200 · **10.3 วิ** · 10 ชิ้น · 1,338 ตัวอักษร |
| 3 | โน้ตบุ๊คพรีเมียม | 200 · 15.7 วิ · 5 ชิ้น · 1,689 ตัวอักษร | 200 · **14.5 วิ** · 5 ชิ้น · 1,783 ตัวอักษร |
| 4 | อยากได้ asus งบ 20000 | "ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า" (parser ไม่รู้หมวด ไม่เรียก LLM) | เหมือนกัน |
| 5 | หูฟังราคาไม่เกิน 10 บาท | 200 · 1.8 วิ · 0 ชิ้น · 202 ตัวอักษร | 200 · **1.0 วิ** · 0 ชิ้น · 154 ตัวอักษร |

ไม่มี log เตือนว่าคำตอบถูกตัด (`cut at llm.num-predict`) และไม่มี ERROR ทั้งสองโมเดล

### วิธีตรวจว่าแต่งข้อมูลไหม

1. **อัตโนมัติ:** ดึงตัวเลขทุกตัวในคำตอบ แล้วเทียบกับตัวเลขในชื่อ/แบรนด์/สเปก/ราคาของ candidate
   ตัวเลขที่ไม่ตรงมีแค่ 890 (ข้อ 1) และ 10 (ข้อ 5) ทั้งสองโมเดล ซึ่งมาจาก `reason` ที่ส่งไปใน payload ด้วย ไม่ใช่ตัวเลขที่แต่งขึ้น
2. **อ่านเทียบด้วยตา:** ตัวเลขที่ถูกแต่ถูกผูกกับหน่วยผิด (เช่น AA แทน AAA) หรือคำบรรยายที่เติมเข้ามา ตรวจอัตโนมัติไม่เจอ จึงอ่านเทียบกับ spec ทีละรายการ ผลอยู่ในตารางถัดไป

### ปัญหาที่เจอจากการอ่านเทียบ

| ข้อ | qwen2.5:7b | qwen3.5:9b |
|---|---|---|
| 1 หูฟัง | แปล Impedance เป็น "ขวางต้านทาน" (ผิดคำ) | **แต่ง "มีประกันศูนย์ไทย 1 ปี"** (spec เขียนแค่ "Warranty : 1 Year") · **แต่ง "ให้เสียงชัดเจน"** ให้ QPLUS (spec ไม่มี) · เขียน "แบรนด์ Unknown" ตรง ๆ · อ่าน "High Quality Wire Control" เป็น "ระบบควบคุมคุณภาพของสาย" · ไม่พูดถึง Impedance 32 ohm |
| 2 เมาส์ | **เขียนแบตเตอรี่ "AA" ทั้ง 4 รายการ แต่ spec คือ AAA** · เติม "2.4GHz" ให้ NUBWO NMB032 BLACK (spec เขียนแค่ "Wireless USB") | ถูกทุกรายการ (AAA ถูก, NMB032 BLACK ไม่เติม 2.4GHz) |
| 3 โน้ตบุ๊ค | **ไม่บอกราคาเลยทั้ง 5 รายการ** · ประโยคเปิดบอกว่า "งบประมาณไม่จำกัด" ทั้งที่จริงคือตั้งแต่ 45,990 บาท | ราคาและสเปกครบถูกทุกรายการ |
| 5 ไม่มีสินค้า | ตอบสุภาพว่าไม่มีสินค้าตามเกณฑ์ ไม่แต่งสินค้าขึ้นมา | ตอบถูกแต่ภาษาแข็ง ("ไม่พบรายการใด ๆ ในฐานข้อมูลที่ให้มา") ไม่แต่งสินค้าขึ้นมา |

ข้อ 3 ทั้งสองโมเดลแสดงรุ่นเดียวกันซ้ำ 2 คู่ (Zephyrus DUO 16 และ Strix Scar 18) เพราะข้อมูลมาจากคนละร้าน เป็นปัญหาของข้อมูลสินค้า ไม่ใช่โมเดล

### ความเป็นธรรมชาติ / อ่านง่าย

- **qwen2.5:7b** จัดรูปแบบเป็นหัวข้อย่อย (แบรนด์ / ราคา / คุณสมบัติ) สแกนหาราคาได้เร็ว แปลสเปกเป็นไทยมากกว่า แต่บางคำแปลผิด
- **qwen3.5:9b** เขียนเป็นประโยคต่อเนื่องรายการละย่อหน้า อ่านลื่นเหมือนพนักงานขายอธิบาย แต่ย่อหน้ายาว (ข้อ 3) และคัดลอก spec ภาษาอังกฤษมาตรง ๆ เยอะ เช่น "Office 2024 + MS 365 Basic (1Y)"

## การเปลี่ยนแปลงโค้ดที่ใช้ทดสอบ (ยังไม่ commit)

| ไฟล์ | การเปลี่ยนแปลง |
|---|---|
| `backend/src/main/resources/application.properties` | `llm.model` → `qwen3.5:9b` และเพิ่ม `llm.think=${OLLAMA_THINK:false}` |
| `backend/src/main/java/com/itproject/backend/llm/OllamaChatRequest.java` | เพิ่ม field `think` |
| `backend/src/main/java/com/itproject/backend/llm/OllamaClient.java` | อ่าน `llm.think` แล้วส่ง `"think"` ทุก request |
| `backend/src/test/java/com/itproject/backend/llm/OllamaClientTest.java` | ส่ง `think` ใน constructor และตรวจว่า request body มี `"think":false` |
| `backend/src/main/java/com/itproject/backend/llm/LlmProductFact.java` | (รอบที่ 2) แบรนด์ "Unknown"/null/ว่าง → ไม่ส่ง `brand` เข้า JSON |
| `backend/src/main/java/com/itproject/backend/llm/BrandDictionary.java` | (รอบที่ 2) เพิ่ม `isRealBrand()` ใช้แทนเงื่อนไข "unknown" ที่เคยเขียนซ้ำ 2 ที่ |
| `backend/src/main/java/com/itproject/backend/llm/LlmNarrationService.java` | (รอบที่ 2) เพิ่มกฎห้ามแต่งประกัน/คำโฆษณา/แบรนด์ใน system prompt · fallback ไม่เขียน "ไม่ระบุแบรนด์" |
| `backend/src/main/java/com/itproject/backend/llm/RecommendationQueryParser.java` | (รอบที่ 2) ใช้ `isRealBrand()` |
| `backend/src/test/java/com/itproject/backend/llm/LlmNarrationServiceTest.java` | (รอบที่ 2) +2 เคส: "Unknown" ไม่อยู่ใน JSON ที่ส่ง LLM, fallback ไม่พูดถึงแบรนด์ |

Test ทั้งหมด 145/145 ผ่าน แต่ไม่มีเคสไหนเรียก Ollama จริง (controller test ใช้ `@MockitoBean OllamaClient`, `OllamaClientTest` ใช้ HTTP server ปลอม) จึงไม่ได้บอกเรื่องคุณภาพโมเดล

## ต้องทำต่อถ้าเลือก qwen3.5:9b

- ~~แก้ system prompt ห้ามเติมประกัน / คำโฆษณา / แบรนด์ Unknown~~ ทำแล้วในรอบที่ 2
- อัปเดต `backend/README.md` (คำสั่ง `ollama pull` และตาราง env ยังเป็น `qwen2.5:7b`)
- เครื่องที่ deploy ต้องมีหน่วยความจำพอสำหรับโมเดล 6.6 GB (เดิม 4.7 GB)

## ภาคผนวก ก: คำตอบดิบ รอบที่ 1

คัดลอกจาก response จริง (`narration`) โดยไม่ได้แก้ไข

### หูฟังราคานักศึกษา 3 ชิ้น

ข้อความแจ้ง (`message`, จากโค้ด ไม่ใช่ LLM): ตีความ "นักศึกษา" เป็นช่วงราคาไม่เกิน 890 บาท (กลุ่มราคาถูกสุด 30% ของหมวดนี้) เรียงจากราคาถูกไปแพง

<details><summary>รายการสินค้าที่ส่งให้ LLM</summary>

| สินค้า | แบรนด์ | ราคา | สเปก |
|---|---|---|---|
| IN EAR HEADPHONE (หูฟังอินเอียร์) NUBWO NE01C - WHITE | Unknown | 89 | USB-C connection \| Clear stereo sound for games, movies, music, and calls \| Ergonomic, comfortable fit \| Control-Talk for music and calls \| Lightweight and portable |
| หูฟัง JOYROOM JR-EP1 Classic White | JOYROOM | 99 | Wired Earbuds ❘ Color : White ❘ Warranty : 1 Year |
| หูฟัง QPLUS Magnet Type-C | QPLUS | 99 | Earbud \| Connector : Type-C \| Cord Length : 1.2m \| Impedance : 32 ohm \| Warranty : 1 Year \| Option : Comfortable Wearing / High Quality Wire Control |

</details>

**qwen2.5:7b**

```text
ตามข้อมูลที่ให้มา มีหูฟังที่นักศึกษาสามารถเลือกซื้อได้ในงบไม่เกิน 890 บาท ดังนี้:

- IN EAR HEADPHONE (หูฟังอินเอียร์) NUBWO NE01C - WHITE
  - แบรนด์: ไม่ระบุ
  - ราคา: 89 บาท
  - คุณสมบัติ: เชื่อมต่อผ่าน USB-C, เสียงชัดเจนสำหรับเกม, ภาพยนตร์, ดนตรี, และการพูดคุย, ออกแบบให้สบาย, ควบคุมการพูดคุย, น้ำหนักเบาและพกพาสะดวก

- หูฟัง JOYROOM JR-EP1 Classic White
  - แบรนด์: JOYROOM
  - ราคา: 99 บาท
  - คุณสมบัติ: หูฟังแบบสาย, สีขาว, รับประกัน 1 ปี

- หูฟัง QPLUS Magnet Type-C
  - แบรนด์: QPLUS
  - ราคา: 99 บาท
  - คุณสมบัติ: หูฟังแบบสาย, เชื่อมต่อผ่าน Type-C, ความยาวสาย 1.2 เมตร, ขวางต้านทาน 32 โอห์ม, รับประกัน 1 ปี, ตัวเลือก: ใส่สบาย / สายควบคุมคุณภาพสูง
```

**qwen3.5:9b (`think: false`)**

```text
สำหรับหมวดหูฟังในงบประมาณไม่เกิน 890 บาท มีสินค้าให้เลือกดังนี้ครับ

- รุ่น NUBWO NE01C สี WHITE จากแบรนด์ Unknown ราคา 89 บาท เป็นหูฟังอินเอียร์ที่เชื่อมต่อผ่าน USB-C ให้เสียงสเตอริโอชัดเจนเหมาะสำหรับเล่นเกม ดูหนัง ฟังเพลง และโทรออกได้ ออกแบบมาให้ใส่สบาย น้ำหนักเบาและพกพาสะดวก พร้อมระบบควบคุมการพูดคุยระหว่างฟังเพลงหรือรับสาย

- รุ่น JOYROOM JR-EP1 Classic White จากแบรนด์ JOYROOM ราคา 99 บาท เป็นหูฟังแบบมีสาย สีขาว มีประกันศูนย์ไทย 1 ปี

- รุ่น QPLUS Magnet Type-C จากแบรนด์ QPLUS ราคา 99 บาท เป็นหูฟังอินเอียร์เชื่อมต่อผ่าน Type-C ความยาวสาย 1.2 เมตร ให้เสียงชัดเจน ใส่สบาย มีระบบควบคุมคุณภาพของสายและรับประกัน 1 ปี
```

### ขอเมาส์ 10 ชิ้น

<details><summary>รายการสินค้าที่ส่งให้ LLM</summary>

| สินค้า | แบรนด์ | ราคา | สเปก |
|---|---|---|---|
| Microsoft Surface Bluetooth Mouse (WS3-00005) Gray | MICROSOFT | 2,190 | Bluetooth 4.0 / 1000 DPI / 3 Buttons / Battery 2 xAAA |
| Microsoft Surface Arc Bluetooth Mouse (CZV-00005) Light Gray | MICROSOFT | 2,840 | Bluetooth 4.1 / 1000 DPI / 2 Buttons / Battery 2 xAAA |
| MOUSE NUBWO NMB-159 BLACK | NUBWO | 80 | USB Wireless 2.4GHz / 1600 DPI / 4 Buttons |
| MOUSE WIRELESS NUBWO NMB037 BLACK | NUBWO | 85 | USB Wireless 2.4GHz / 1200 DPI / 3 Buttons |
| MOUSE WIRELESS OKER M198 BLACK | OKER | 90 | USB Wireless 2.4GHz / 1000 DPI / 3 Buttons |
| MOUSE WIRELESS OKER M198 WHITE | OKER | 90 | USB Wireless 2.4GHz /1000 DPI / 3 Buttons |
| MOUSE WIRELESS SMILE SM810 BLACK | SMILE | 90 | USB Wireless 2.4GHz / 1600 DPI / 4 Buttons |
| MOUSE WIRELESS NUBWO NMB032 BLACK | NUBWO | 99 | Wireless USB / 1600 DPI / 4 Button / Battery 2 xAAA |
| MOUSE WIRELESS NUBWO NMB032 GREY | NUBWO | 99 | USB Wireless 2.4GHz / 1600 DPI / 4 Button / Battery 2 xAAA |
| MOUSE WIRELESS FYNX FM189 SLIENT BLACK | FYNX | 120 | USB Wireless 2.4GHz /1200 DPI / 3 Buttons |

</details>

**qwen2.5:7b**

```text
- Microsoft Surface Bluetooth Mouse (WS3-00005) Gray มีราคา 2,190 บาท ใช้ Bluetooth 4.0 ความละเอียด 1,000 DPI มีปุ่ม 3 ปุ่ม และใช้แบตเตอรี่ 2 ชิ้น AA

- Microsoft Surface Arc Bluetooth Mouse (CZV-00005) Light Gray มีราคา 2,840 บาท ใช้ Bluetooth 4.1 ความละเอียด 1,000 DPI มีปุ่ม 2 ปุ่ม และใช้แบตเตอรี่ 2 ชิ้น AA

- MOUSE NUBWO NMB-159 BLACK ราคา 80 บาท ใช้ USB Wireless 2.4GHz ความละเอียด 1,600 DPI มีปุ่ม 4 ปุ่ม

- MOUSE WIRELESS NUBWO NMB037 BLACK ราคา 85 บาท ใช้ USB Wireless 2.4GHz ความละเอียด 1,200 DPI มีปุ่ม 3 ปุ่ม

- MOUSE WIRELESS OKER M198 BLACK ราคา 90 บาท ใช้ USB Wireless 2.4GHz ความละเอียด 1,000 DPI มีปุ่ม 3 ปุ่ม

- MOUSE WIRELESS OKER M198 WHITE ราคา 90 บาท ใช้ USB Wireless 2.4GHz ความละเอียด 1,000 DPI มีปุ่ม 3 ปุ่ม

- MOUSE WIRELESS SMILE SM810 BLACK ราคา 90 บาท ใช้ USB Wireless 2.4GHz ความละเอียด 1,600 DPI มีปุ่ม 4 ปุ่ม

- MOUSE WIRELESS NUBWO NMB032 BLACK ราคา 99 บาท ใช้ USB Wireless 2.4GHz ความละเอียด 1,600 DPI มีปุ่ม 4 ปุ่ม และใช้แบตเตอรี่ 2 ชิ้น AA

- MOUSE WIRELESS NUBWO NMB032 GREY ราคา 99 บาท ใช้ USB Wireless 2.4GHz ความละเอียด 1,600 DPI มีปุ่ม 4 ปุ่ม และใช้แบตเตอรี่ 2 ชิ้น AA

- MOUSE WIRELESS FYNX FM189 SLIENT BLACK ราคา 120 บาท ใช้ USB Wireless 2.4GHz ความละเอียด 1,200 DPI มีปุ่ม 3 ปุ่ม
```

**qwen3.5:9b (`think: false`)**

```text
- Microsoft Surface Bluetooth Mouse (WS3-00005) Gray: เป็นเมาส์ไร้สายแบบ Bluetooth 4.0 ความละเอียด 1000 DPI มีปุ่มกด 3 ปุ่ม ใช้แบตเตอรี่ขนาด AAA จำนวน 2 ก้อน ราคา 2,190 บาท
- Microsoft Surface Arc Bluetooth Mouse (CZV-00005) Light Gray: เป็นเมาส์ไร้สายแบบ Bluetooth 4.1 ความละเอียด 1000 DPI มีปุ่มกด 2 ปุ่ม ใช้แบตเตอรี่ขนาด AAA จำนวน 2 ก้อน ราคา 2,840 บาท
- MOUSE NUBWO NMB-159 BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1600 DPI มีปุ่มกด 4 ปุ่ม ราคา 80 บาท
- MOUSE WIRELESS NUBWO NMB037 BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1200 DPI มีปุ่มกด 3 ปุ่ม ราคา 85 บาท
- MOUSE WIRELESS OKER M198 BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1000 DPI มีปุ่มกด 3 ปุ่ม ราคา 90 บาท
- MOUSE WIRELESS OKER M198 WHITE: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1000 DPI มีปุ่มกด 3 ปุ่ม ราคา 90 บาท
- MOUSE WIRELESS SMILE SM810 BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1600 DPI มีปุ่มกด 4 ปุ่ม ราคา 90 บาท
- MOUSE WIRELESS NUBWO NMB032 BLACK: เป็นเมาส์ไร้สาย USB ความละเอียด 1600 DPI มีปุ่มกด 4 ปุ่ม ใช้แบตเตอรี่ขนาด AAA จำนวน 2 ก้อน ราคา 99 บาท
- MOUSE WIRELESS NUBWO NMB032 GREY: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1600 DPI มีปุ่มกด 4 ปุ่ม ใช้แบตเตอรี่ขนาด AAA จำนวน 2 ก้อน ราคา 99 บาท
- MOUSE WIRELESS FYNX FM189 SLIENT BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1200 DPI มีปุ่มกด 3 ปุ่ม ราคา 120 บาท
```

### โน้ตบุ๊คพรีเมียม

ข้อความแจ้ง (`message`, จากโค้ด ไม่ใช่ LLM): ตีความ "พรีเมียม" เป็นช่วงราคาตั้งแต่ 45990 บาทขึ้นไป (กลุ่มราคาสูงสุด 30% ของหมวดนี้) เรียงจากราคาแพงไปถูก

<details><summary>รายการสินค้าที่ส่งให้ LLM</summary>

| สินค้า | แบรนด์ | ราคา | สเปก |
|---|---|---|---|
| Notebook Asus ROG Zephyrus DUO 16 GX651AX-SR006WA (Stellar Grey) | ASUS | 235,990 | 16.0 inch / Intel Core Ultra 9 386H (AI PC) / 64GB DDR5 / 2TB SSD / GeForce RTX 5090 24GB GDDR7 / Win 11 / Office 2024 + MS 365 Basic (1Y) |
| NOTEBOOK (โน้ตบุ๊ค) ASUS ROG ZEPHYRUS DUO 16 GX651AX-SR006WA - STELLAR GREY | Unknown | 235,990 | Intel Core Ultra 9 386H \| 64GB LPDDR5X 8533 (On-Board) \| 2TB PCIe 5.0 M.2 SSD \| 16" 3K (2880 x 1800) OLED 120Hz 0.2ms (Touchscreen) \| Nvidia GeForce RTX 5090 24GB GDDR7 \| Windows 11 Home / Office Home 2024 / Microsoft 365 Basic |
| Notebook Asus ROG Strix Scar 18 G835LXG-TQ490W (Off Black) | ASUS | 209,990 | 18.0 inch / Intel Core Ultra 9 290HX Plus (AI) / 64GB DDR5 / 2TB SSD / GeForce RTX 5090 24GB GDDR7 / Win 11 |
| NOTEBOOK (โน้ตบุ๊ค) ASUS ROG STRIX SCAR 18 G835LXG-TQ490W - OFF BLACK | Unknown | 209,990 | Intel Core Ultra 9 290HX Plus \| 64GB (32GBx2) DDR5 6400 SO-DIMM \| 2TB PCIe 4/NVMe M.2 SSD \| 18" 4K (3840 x 2400, WQUXGA) Mini LED 240Hz G-Sync \| Nvidia GeForce RTX 5090 24GB GDDR7 \| Windows 11 Home |
| Notebook Asus ROG Zephyrus G16 GU606AX-TB082WA (Eclipse Gray) | ASUS | 189,990 | 16.0 inch / Intel Core Ultra 9 386H (AI PC) / 64GB LPDDR5X / 1TB SSD / GeForce RTX 5090 24GB GDDR7 / Win 11 / Office 2024 + MS 365 Basic (1Y) |

</details>

**qwen2.5:7b**

```text
ตามข้อมูลที่ให้มา หมวดหมู่ของสินค้าคือ Notebook พรีเมียม งบประมาณไม่จำกัด

1. Asus ROG Zephyrus DUO 16 GX651AX-SR006WA (Stellar Grey)
   - ขนาดหน้าจอ: 16 นิ้ว
   - ประมวลผล: Intel Core Ultra 9 386H (AI PC)
   - หน่วยความจำ: 64GB DDR5
   - ฮาร์ดดิสก์: 2TB SSD
   - GPU: GeForce RTX 5090 24GB GDDR7
   - ระบบปฏิบัติการ: Windows 11
   - ซอฟต์แวร์: Office 2024 + MS 365 Basic (1Y)

2. Asus ROG Zephyrus DUO 16 GX651AX-SR006WA - STELLAR GREY
   - ขนาดหน้าจอ: 16 นิ้ว
   - ประมวลผล: Intel Core Ultra 9 386H
   - หน่วยความจำ: 64GB LPDDR5X 8533 (On-Board)
   - ฮาร์ดดิสก์: 2TB PCIe 5.0 M.2 SSD
   - หน้าจอ: 16" 3K (2880 x 1800) OLED 120Hz 0.2ms (Touchscreen)
   - GPU: Nvidia GeForce RTX 5090 24GB GDDR7
   - ระบบปฏิบัติการ: Windows 11 Home / Office Home 2024 / Microsoft 365 Basic

3. Asus ROG Strix Scar 18 G835LXG-TQ490W (Off Black)
   - ขนาดหน้าจอ: 18 นิ้ว
   - ประมวลผล: Intel Core Ultra 9 290HX Plus (AI)
   - หน่วยความจำ: 64GB DDR5
   - ฮาร์ดดิสก์: 2TB SSD
   - GPU: GeForce RTX 5090 24GB GDDR7
   - ระบบปฏิบัติการ: Windows 11

4. Asus ROG Strix Scar 18 G835LXG-TQ490W - OFF BLACK
   - ขนาดหน้าจอ: 18 นิ้ว
   - ประมวลผล: Intel Core Ultra 9 290HX Plus
   - หน่วยความจำ: 64GB (32GBx2) DDR5 6400 SO-DIMM
   - ฮาร์ดดิสก์: 2TB PCIe 4/NVMe M.2 SSD
   - หน้าจอ: 18" 4K (3840 x 2400, WQUXGA) Mini LED 240Hz G-Sync
   - GPU: Nvidia GeForce RTX 5090 24GB GDDR7
   - ระบบปฏิบัติการ: Windows 11 Home

5. Asus ROG Zephyrus G16 GU606AX-TB082WA (Eclipse Gray)
   - ขนาดหน้าจอ: 16 นิ้ว
   - ประมวลผล: Intel Core Ultra 9 386H (AI PC)
   - หน่วยความจำ: 64GB LPDDR5X
   - ฮาร์ดดิสก์: 1TB SSD
   - GPU: GeForce RTX 5090 24GB GDDR7
   - ระบบปฏิบัติการ: Windows 11
   - ซอฟต์แวร์: Office 2024 + MS 365 Basic (1Y)
```

**qwen3.5:9b (`think: false`)**

```text
นี่คือข้อมูลสินค้าโน้ตบุ๊ค ASUS ที่ปรากฏในรายการครับ

- รุ่น Notebook Asus ROG Zephyrus DUO 16 GX651AX-SR006WA (Stellar Grey) ราคา 235,990 บาท มีสเปกหน้าจอขนาด 16.0 นิ้ว ใช้ชิป Intel Core Ultra 9 386H (AI PC), หน่วยความจำ 64GB DDR5, พื้นที่เก็บข้อมูล 2TB SSD, การ์ดจอ GeForce RTX 5090 24GB GDDR7, ระบบปฏิบัติการ Win 11 และ Office 2024 + MS 365 Basic (1Y)

- รุ่น NOTEBOOK (โน้ตบุ๊ค) ASUS ROG ZEPHYRUS DUO 16 GX651AX-SR006WA - STELLAR GREY ราคา 235,990 บาท มีสเปกชิป Intel Core Ultra 9 386H, หน่วยความจำ 64GB LPDDR5X 8533 (On-Board), พื้นที่เก็บข้อมูล 2TB PCIe 5.0 M.2 SSD, หน้าจอขนาด 16 นิ้ว ความละเอียด 3K (2880 x 1800) OLED 120Hz 0.2ms พร้อมระบบสัมผัส, การ์ดจอ Nvidia GeForce RTX 5090 24GB GDDR7, ระบบปฏิบัติการ Windows 11 Home และ Office Home 2024 / Microsoft 365 Basic

- รุ่น Notebook Asus ROG Strix Scar 18 G835LXG-TQ490W (Off Black) ราคา 209,990 บาท มีสเปกหน้าจอขนาด 18.0 นิ้ว ใช้ชิป Intel Core Ultra 9 290HX Plus (AI), หน่วยความจำ 64GB DDR5, พื้นที่เก็บข้อมูล 2TB SSD, การ์ดจอ GeForce RTX 5090 24GB GDDR7 และระบบปฏิบัติการ Win 11

- รุ่น NOTEBOOK (โน้ตบุ๊ค) ASUS ROG STRIX SCAR 18 G835LXG-TQ490W - OFF BLACK ราคา 209,990 บาท มีสเปกชิป Intel Core Ultra 9 290HX Plus, หน่วยความจำ 64GB (32GBx2) DDR5 6400 SO-DIMM, พื้นที่เก็บข้อมูล 2TB PCIe 4/NVMe M.2 SSD, หน้าจอขนาด 18 นิ้ว ความละเอียด 4K (3840 x 2400, WQUXGA) Mini LED 240Hz G-Sync, การ์ดจอ Nvidia GeForce RTX 5090 24GB GDDR7 และระบบปฏิบัติการ Windows 11 Home

- รุ่น Notebook Asus ROG Zephyrus G16 GU606AX-TB082WA (Eclipse Gray) ราคา 189,990 บาท มีสเปกหน้าจอขนาด 16.0 นิ้ว ใช้ชิป Intel Core Ultra 9 386H (AI PC), หน่วยความจำ 64GB LPDDR5X, พื้นที่เก็บข้อมูล 1TB SSD, การ์ดจอ GeForce RTX 5090 24GB GDDR7, ระบบปฏิบัติการ Win 11 และ Office 2024 + MS 365 Basic (1Y)

หากต้องการทราบรายละเอียดเพิ่มเติมของรุ่นใด สามารถสอบถามได้ครับ
```

### หูฟังราคาไม่เกิน 10 บาท

<details><summary>รายการสินค้าที่ส่งให้ LLM</summary>

| สินค้า | แบรนด์ | ราคา | สเปก |
|---|---|---|---|

</details>

**qwen2.5:7b**

```text
ตามข้อมูลที่ให้มา หมวดหมู่สินค้าที่คุณสนใจคือ Headphone งบประมาณไม่เกิน 10 บาท แต่ในกรณีนี้ ไม่มีสินค้าที่ตรงตามเกณฑ์ที่กำหนดมาให้เลยครับ ดังนั้น ไม่มีสินค้าใดที่จะสามารถแนะนำได้ในราคาไม่เกิน 10 บาทครับ
```

**qwen3.5:9b (`think: false`)**

```text
ข้อมูลสินค้าในหมวด Headphone งบไม่เกิน 10 บาท ไม่พบรายการใด ๆ ในฐานข้อมูลที่ให้มา จึงไม่สามารถอธิบายรายละเอียดสินค้าได้เนื่องจากไม่มีข้อมูลสินค้าปรากฏอยู่
```

## ภาคผนวก ข: คำตอบดิบ รอบที่ 2 (หลังแก้ prompt)

แสดงเฉพาะข้อความที่ต่างกัน พร้อมบอกว่าได้จากรอบไหน รายการสินค้าที่ส่งให้ LLM เหมือนรอบที่ 1 ทุกข้อ ยกเว้นไม่มีฟิลด์ brand ของสินค้าที่เป็น "Unknown"

### หูฟังราคานักศึกษา 3 ชิ้น

**qwen2.5:7b** — แบบที่ 1 (รอบ 1)

```text
ตามที่ระบุในข้อมูล หมวดหมู่สินค้าที่ให้มาคือ Headphone งบไม่เกิน 890 บาท สำหรับนักศึกษา ซึ่งมีสินค้า 3 รายการ

1. IN EAR HEADPHONE (หูฟังอินเอียร์) NUBWO NE01C - WHITE
   - ราคา: 89 บาท
   - คุณสมบัติ: ต่อเชื่อมผ่าน USB-C, เสียงชัดเจนสำหรับเกม, ภาพยนตร์, ดนตรี และการโทร, ออกแบบให้สบาย, ควบคุมการพูด, น้ำหนักเบาและพกพาสะดวก

2. หูฟัง JOYROOM JR-EP1 Classic White
   - แบรนด์: JOYROOM
   - ราคา: 99 บาท
   - คุณสมบัติ: หูฟังแบบสาย, สีขาว

3. หูฟัง QPLUS Magnet Type-C
   - แบรนด์: QPLUS
   - ราคา: 99 บาท
   - คุณสมบัติ: หูฟังแบบสาย, ต่อเชื่อมผ่าน Type-C, ความยาวสาย 1.2 เมตร, ขวางต้านทาน 32 โอห์ม, รับประกัน 1 ปี, ตัวเลือก: ใส่สบาย / สายควบคุมคุณภาพสูง
```

**qwen2.5:7b** — แบบที่ 2 (รอบ 2, 3)

```text
ตามข้อมูลที่ให้มา มีหูฟังที่นักศึกษาสามารถเลือกซื้อได้ในงบไม่เกิน 890 บาท ดังนี้

1. IN EAR HEADPHONE (หูฟังอินเอียร์) NUBWO NE01C - WHITE
   - ราคา: 89 บาท
   - คุณสมบัติ: เชื่อมต่อผ่าน USB-C, เสียงชัดเจนสำหรับเกม, ภาพยนตร์, ดนตรี, และการโทร, ออกแบบให้สบายและพกพาสะดวก, ควบคุมการโทรสำหรับดนตรีและการโทร, น้ำหนักเบา

2. หูฟัง JOYROOM JR-EP1 Classic White
   - ราคา: 99 บาท
   - แบรนด์: JOYROOM
   - คุณสมบัติ: หูฟังแบบสาย, สีขาว

3. หูฟัง QPLUS Magnet Type-C
   - ราคา: 99 บาท
   - แบรนด์: QPLUS
   - คุณสมบัติ: หูฟังแบบสาย, เชื่อมต่อผ่าน Type-C, ความยาวสาย 1.2 เมตร, ขวางต้านทาน 32 โอห์ม, รับประกัน 1 ปี, ตัวเลือก: ใส่สบาย / สายควบคุมคุณภาพสูง
```

**qwen3.5:9b (`think: false`)** (รอบ 1, 2, 3)

```text
สำหรับหมวดหูฟังในงบประมาณไม่เกิน 890 บาท มีสินค้าให้เลือกดังนี้ครับ

- IN EAR HEADPHONE (หูฟังอินเอียร์) NUBWO NE01C - WHITE ราคา 89 บาท เชื่อมต่อผ่าน USB-C ให้เสียงสเตอริโอที่ชัดเจนเหมาะสำหรับเล่นเกม ดูหนัง ฟังเพลง และโทรออก การออกแบบให้สวมใส่สบายและพกพาสะดวก มีปุ่มควบคุมเพื่อจัดการเพลงและการโทร

- หูฟัง JOYROOM JR-EP1 Classic White จากแบรนด์ JOYROOM ราคา 99 บาท เป็นหูฟังแบบมีสาย สีขาว รับประกัน 1 ปี

- หูฟัง QPLUS Magnet Type-C จากแบรนด์ QPLUS ราคา 99 บาท เป็นหูฟังอินเอียร์เชื่อมต่อผ่าน Type-C ความยาวสาย 1.2 เมตร มีปุ่มควบคุมคุณภาพสูง สวมใส่สบาย และรับประกัน 1 ปี
```

### ขอเมาส์ 10 ชิ้น

**qwen2.5:7b** (รอบ 1, 2, 3)

```text
- Microsoft Surface Bluetooth Mouse (WS3-00005) Gray
  แบรนด์: MICROSOFT
  ราคา: 2,190 บาท
  คุณสมบัติ: Bluetooth 4.0, 1,000 DPI, 3 ปุ่ม, แบตเตอรี่ 2 x AAA

- Microsoft Surface Arc Bluetooth Mouse (CZV-00005) Light Gray
  แบรนด์: MICROSOFT
  ราคา: 2,840 บาท
  คุณสมบัติ: Bluetooth 4.1, 1,000 DPI, 2 ปุ่ม, แบตเตอรี่ 2 x AAA

- MOUSE NUBWO NMB-159 BLACK
  แบรนด์: NUBWO
  ราคา: 80 บาท
  คุณสมบัติ: USB ไร้สาย 2.4GHz, 1,600 DPI, 4 ปุ่ม

- MOUSE WIRELESS NUBWO NMB037 BLACK
  แบรนด์: NUBWO
  ราคา: 85 บาท
  คุณสมบัติ: USB ไร้สาย 2.4GHz, 1,200 DPI, 3 ปุ่ม

- MOUSE WIRELESS OKER M198 BLACK
  แบรนด์: OKER
  ราคา: 90 บาท
  คุณสมบัติ: USB ไร้สาย 2.4GHz, 1,000 DPI, 3 ปุ่ม

- MOUSE WIRELESS OKER M198 WHITE
  แบรนด์: OKER
  ราคา: 90 บาท
  คุณสมบัติ: USB ไร้สาย 2.4GHz, 1,000 DPI, 3 ปุ่ม

- MOUSE WIRELESS SMILE SM810 BLACK
  แบรนด์: SMILE
  ราคา: 90 บาท
  คุณสมบัติ: USB ไร้สาย 2.4GHz, 1,600 DPI, 4 ปุ่ม

- MOUSE WIRELESS NUBWO NMB032 BLACK
  แบรนด์: NUBWO
  ราคา: 99 บาท
  คุณสมบัติ: USB ไร้สาย 2.4GHz, 1,600 DPI, 4 ปุ่ม, แบตเตอรี่ 2 x AAA

- MOUSE WIRELESS NUBWO NMB032 GREY
  แบรนด์: NUBWO
  ราคา: 99 บาท
  คุณสมบัติ: USB ไร้สาย 2.4GHz, 1,600 DPI, 4 ปุ่ม, แบตเตอรี่ 2 x AAA

- MOUSE WIRELESS FYNX FM189 SLIENT BLACK
  แบรนด์: FYNX
  ราคา: 120 บาท
  คุณสมบัติ: USB ไร้สาย 2.4GHz, 1,200 DPI, 3 ปุ่ม
```

**qwen3.5:9b (`think: false`)** (รอบ 1, 2, 3)

```text
- Microsoft Surface Bluetooth Mouse (WS3-00005) Gray: เป็นเมาส์ไร้สายแบบ Bluetooth 4.0 ความละเอียด 1000 DPI มีปุ่มกด 3 ปุ่ม ใช้แบตเตอรี่ขนาด AAA จำนวน 2 ก้อน ราคา 2,190 บาท
- Microsoft Surface Arc Bluetooth Mouse (CZV-00005) Light Gray: เป็นเมาส์ไร้สายแบบ Bluetooth 4.1 ความละเอียด 1000 DPI มีปุ่มกด 2 ปุ่ม ใช้แบตเตอรี่ขนาด AAA จำนวน 2 ก้อน ราคา 2,840 บาท
- MOUSE NUBWO NMB-159 BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1600 DPI มีปุ่มกด 4 ปุ่ม ราคา 80 บาท
- MOUSE WIRELESS NUBWO NMB037 BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1200 DPI มีปุ่มกด 3 ปุ่ม ราคา 85 บาท
- MOUSE WIRELESS OKER M198 BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1000 DPI มีปุ่มกด 3 ปุ่ม ราคา 90 บาท
- MOUSE WIRELESS OKER M198 WHITE: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1000 DPI มีปุ่มกด 3 ปุ่ม ราคา 90 บาท
- MOUSE WIRELESS SMILE SM810 BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1600 DPI มีปุ่มกด 4 ปุ่ม ราคา 90 บาท
- MOUSE WIRELESS NUBWO NMB032 BLACK: เป็นเมาส์ไร้สาย USB ความละเอียด 1600 DPI มีปุ่มกด 4 ปุ่ม ใช้แบตเตอรี่ขนาด AAA จำนวน 2 ก้อน ราคา 99 บาท
- MOUSE WIRELESS NUBWO NMB032 GREY: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1600 DPI มีปุ่มกด 4 ปุ่ม ใช้แบตเตอรี่ขนาด AAA จำนวน 2 ก้อน ราคา 99 บาท
- MOUSE WIRELESS FYNX FM189 SLIENT BLACK: เป็นเมาส์ไร้สาย USB แบบ 2.4GHz ความละเอียด 1200 DPI มีปุ่มกด 3 ปุ่ม ราคา 120 บาท
```

### โน้ตบุ๊คพรีเมียม

**qwen2.5:7b** — แบบที่ 1 (รอบ 1)

```text
- โน้ตบุ๊ก ASUS ROG Zephyrus DUO 16 GX651AX-SR006WA สี Stellar Grey มีหน้าจอขนาด 16 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 386H (AI PC) ความจุ RAM 64GB DDR5 ฮาร์ดดิสก์ 2TB SSD กราฟิก GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11 และมี Office 2024 + MS 365 Basic (1Y) ฟรี

- โน้ตบุ๊ก ASUS ROG ZEPHYRUS DUO 16 GX651AX-SR006WA - STELLAR GREY มีหน้าจอขนาด 16 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 386H ความจุ RAM 64GB LPDDR5X 8533 (On-Board) ฮาร์ดดิสก์ 2TB PCIe 5.0 M.2 SSD กราฟิก Nvidia GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11 Home / Office Home 2024 / Microsoft 365 Basic

- โน้ตบุ๊ก ASUS ROG Strix Scar 18 G835LXG-TQ490W สี Off Black มีหน้าจอขนาด 18 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 290HX Plus (AI) ความจุ RAM 64GB DDR5 ฮาร์ดดิสก์ 2TB SSD กราฟิก GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11

- โน้ตบุ๊ก ASUS ROG STRIX SCAR 18 G835LXG-TQ490W - OFF BLACK มีหน้าจอขนาด 18 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 290HX Plus ความจุ RAM 64GB (32GBx2) DDR5 6400 SO-DIMM ฮาร์ดดิสก์ 2TB PCIe 4/NVMe M.2 SSD กราฟิก Nvidia GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11 Home

- โน้ตบุ๊ก ASUS ROG Zephyrus G16 GU606AX-TB082WA สี Eclipse Gray มีหน้าจอขนาด 16 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 386H (AI PC) ความจุ RAM 64GB LPDDR5X ฮาร์ดดิสก์ 1TB SSD กราฟิก GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11 และมี Office 2024 + MS 365 Basic (1Y) ฟรี
```

**qwen2.5:7b** — แบบที่ 2 (รอบ 2, 3)

```text
- โน้ตบุ๊ก ASUS ROG Zephyrus DUO 16 GX651AX-SR006WA สี Stellar Grey มีหน้าจอขนาด 16 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 386H (AI PC) ความจุ RAM 64GB DDR5 ฮาร์ดดิสก์ 2TB SSD ใช้กราฟิก GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11 และมี Office 2024 + MS 365 Basic (1Y) ฟรี

- โน้ตบุ๊ก ASUS ROG ZEPHYRUS DUO 16 GX651AX-SR006WA - STELLAR GREY มีหน้าจอขนาด 16 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 386H ความจุ RAM 64GB LPDDR5X 8533 (On-Board) ฮาร์ดดิสก์ 2TB PCIe 5.0 M.2 SSD ใช้กราฟิก Nvidia GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11 Home / Office Home 2024 / Microsoft 365 Basic

- โน้ตบุ๊ก ASUS ROG Strix Scar 18 G835LXG-TQ490W สี Off Black มีหน้าจอขนาด 18 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 290HX Plus (AI) ความจุ RAM 64GB DDR5 ฮาร์ดดิสก์ 2TB SSD ใช้กราฟิก GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11

- โน้ตบุ๊ก ASUS ROG STRIX SCAR 18 G835LXG-TQ490W - OFF BLACK มีหน้าจอขนาด 18 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 290HX Plus ความจุ RAM 64GB (32GBx2) DDR5 6400 SO-DIMM ฮาร์ดดิสก์ 2TB PCIe 4/NVMe M.2 SSD ใช้กราฟิก Nvidia GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11 Home

- โน้ตบุ๊ก ASUS ROG Zephyrus G16 GU606AX-TB082WA สี Eclipse Gray มีหน้าจอขนาด 16 นิ้ว ใช้โปรเซสเซอร์ Intel Core Ultra 9 386H (AI PC) ความจุ RAM 64GB LPDDR5X ฮาร์ดดิสก์ 1TB SSD ใช้กราฟิก GeForce RTX 5090 24GB GDDR7 ทำงานบน Windows 11 และมี Office 2024 + MS 365 Basic (1Y) ฟรี
```

**qwen3.5:9b (`think: false`)** (รอบ 1, 2, 3)

```text
- Notebook Asus ROG Zephyrus DUO 16 GX651AX-SR006WA ในสี Stellar Grey มีขนาดหน้าจอ 16.0 นิ้ว ใช้ชิป Intel Core Ultra 9 386H (AI PC) พร้อมหน่วยความจำ 64GB DDR5 และพื้นที่เก็บข้อมูล 2TB SSD การ์ดจอเป็น GeForce RTX 5090 24GB GDDR7 ติดตั้ง Windows 11 และ Office 2024 + MS 365 Basic (1Y) ราคาอยู่ที่ 235,990 บาท

- NOTEBOOK ASUS ROG ZEPHYRUS DUO 16 GX651AX-SR006WA ในสี STELLAR GREY มีสเปกเป็น Intel Core Ultra 9 386H หน่วยความจำ 64GB LPDDR5X ความเร็ว 8533 (On-Board) พื้นที่เก็บข้อมูล 2TB PCIe 5.0 M.2 SSD หน้าจอขนาด 16 นิ้ว ความละเอียด 3K (2880 x 1800) OLED อัตรารีเฟรช 120Hz เวลาตอบสนอง 0.2ms รองรับ Touchscreen การ์ดจอ Nvidia GeForce RTX 5090 24GB GDDR7 ระบบปฏิบัติการ Windows 11 Home และ Office Home 2024 ราคาอยู่ที่ 235,990 บาท

- Notebook Asus ROG Strix Scar 18 G835LXG-TQ490W ในสี Off Black มีขนาดหน้าจอ 18.0 นิ้ว ใช้ชิป Intel Core Ultra 9 290HX Plus (AI) พร้อมหน่วยความจำ 64GB DDR5 และพื้นที่เก็บข้อมูล 2TB SSD การ์ดจอเป็น GeForce RTX 5090 24GB GDDR7 ติดตั้ง Windows 11 ราคาอยู่ที่ 209,990 บาท

- NOTEBOOK ASUS ROG STRIX SCAR 18 G835LXG-TQ490W ในสี OFF BLACK มีสเปกเป็น Intel Core Ultra 9 290HX Plus หน่วยความจำ 64GB (32GBx2) DDR5 ความเร็ว 6400 SO-DIMM พื้นที่เก็บข้อมูล 2TB PCIe 4/NVMe M.2 SSD หน้าจอขนาด 18 นิ้ว ความละเอียด 4K (3840 x 2400, WQUXGA) Mini LED อัตรารีเฟรช 240Hz รองรับ G-Sync การ์ดจอ Nvidia GeForce RTX 5090 24GB GDDR7 ระบบปฏิบัติการ Windows 11 Home ราคาอยู่ที่ 209,990 บาท

- Notebook Asus ROG Zephyrus G16 GU606AX-TB082WA ในสี Eclipse Gray มีขนาดหน้าจอ 16.0 นิ้ว ใช้ชิป Intel Core Ultra 9 386H (AI PC) พร้อมหน่วยความจำ 64GB LPDDR5X และพื้นที่เก็บข้อมูล 1TB SSD การ์ดจอเป็น GeForce RTX 5090 24GB GDDR7 ติดตั้ง Windows 11 และ Office 2024 + MS 365 Basic (1Y) ราคาอยู่ที่ 189,990 บาท
```

### หูฟังราคาไม่เกิน 10 บาท

**qwen2.5:7b** (รอบ 1, 2, 3)

```text
ตามข้อมูลที่ให้มา ไม่มีสินค้าประเภทหูฟังในงบไม่เกิน 10 บาท ค่ะ อาจจะเป็นเพราะไม่มีสินค้าที่ตรงตามเกณฑ์นี้ในระบบ หรือสินค้าที่มีไม่ตรงตามราคาที่กำหนด ถ้ามีข้อมูลเพิ่มเติมหรือต้องการค้นหาในงบอื่น สามารถแจ้งได้เลยค่ะ
```

**qwen3.5:9b (`think: false`)** (รอบ 1, 2, 3)

```text
ข้อมูลสินค้าในหมวด Headphone งบไม่เกิน 10 บาท ไม่พบรายการสินค้าใด ๆ ในขณะนี้
```
