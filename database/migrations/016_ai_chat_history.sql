-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/016_ai_chat_history.sql
--
-- บทสนทนากับ AI แนะนำสินค้า (เปิดอ่านย้อนหลังจากหน้า /history ได้อย่างเดียว) — เฉพาะผู้ที่ล็อกอิน
--   ai_chat          1 แถว = 1 แชท (เริ่มเมื่อเปิดหน้าแชท / กด "เริ่มแชทใหม่")
--     client_key     รหัสแชทที่หน้าเว็บสุ่มขึ้น (UUID) — ไม่ซ้ำภายในผู้ใช้คนเดียวกัน
--   ai_chat_message  ข้อความในแชทเรียงตาม id
--     role           USER = ผู้ใช้พิมพ์, BOT = คำตอบ (ข้อความแจ้ง + คำอธิบายของ AI รวมกันแบบที่หน้าแชทแสดง)
--     products       สินค้าที่แนะนำ ณ ตอนนั้น เป็น JSON (ชื่อ/ราคา/รูป ณ ตอนตอบ) — ราคาเปลี่ยน/สินค้าถูกลบทีหลังก็ยังอ่านได้เหมือนเดิม
--   user_activity.chat_id  แถวค้นหาผ่าน AI ที่มาจากแชทนี้ — หน้า /history รวมเป็นรายการเดียวต่อแชท
--                          ลบแชท = ลบแถวประวัติของแชทนั้นด้วย (ON DELETE CASCADE)

CREATE TABLE IF NOT EXISTS ai_chat (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_key  VARCHAR(64) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_ai_chat_user_key UNIQUE (user_id, client_key)
);

CREATE TABLE IF NOT EXISTS ai_chat_message (
    id          BIGSERIAL PRIMARY KEY,
    chat_id     BIGINT NOT NULL REFERENCES ai_chat(id) ON DELETE CASCADE,
    role        VARCHAR(10) NOT NULL CHECK (role IN ('USER', 'BOT')),
    text        TEXT,
    products    TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ai_chat_message_chat ON ai_chat_message(chat_id, id);

ALTER TABLE user_activity ADD COLUMN IF NOT EXISTS chat_id BIGINT REFERENCES ai_chat(id) ON DELETE CASCADE;
CREATE INDEX IF NOT EXISTS idx_user_activity_chat ON user_activity(chat_id);
