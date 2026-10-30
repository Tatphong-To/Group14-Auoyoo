CREATE TABLE IF NOT EXISTS products (
    id              SERIAL PRIMARY KEY,
    category        TEXT NOT NULL,
    brand           TEXT,
    -- แบรนด์ที่ใช้แสดง/กรอง: ร้านระบุ > หาจากชื่อสินค้า > Unknown (migration 014, scraper/processing/brand_resolver.py)
    display_brand   TEXT,
    product_name    TEXT NOT NULL,
    specification   TEXT,
    price_min       NUMERIC,
    price_max       NUMERIC,
    url             TEXT UNIQUE NOT NULL,
    image           TEXT,
    scrape_datetime TIMESTAMP,
    source          TEXT,
    created_at      TIMESTAMP DEFAULT NOW(),
    updated_at      TIMESTAMP DEFAULT NOW(),
    -- สินค้าที่ไม่ควรถูก AI แนะนำ (เช่น LED Wall ในหมวด Monitor) — ตั้งค่าด้วย migrations/006
    exclude_from_recommend BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_products_category ON products(category);
CREATE INDEX IF NOT EXISTS idx_products_brand ON products(brand);
CREATE INDEX IF NOT EXISTS idx_products_display_brand ON products(display_brand);
CREATE INDEX IF NOT EXISTS idx_products_source ON products(source);

CREATE TABLE IF NOT EXISTS users (
    id         BIGSERIAL PRIMARY KEY,
    username   VARCHAR(50) NOT NULL UNIQUE,
    email      VARCHAR(100) NOT NULL UNIQUE,
    password   VARCHAR(255),                 -- null = สมัครด้วย Google และยังไม่ได้ตั้งรหัสผ่าน (migration 017)
    full_name  VARCHAR(100),
    role       VARCHAR(20) NOT NULL DEFAULT 'USER',
    avatar_url TEXT,
    avatar_public_id VARCHAR(255),           -- public_id ของรูปบน Cloudinary (migration 009)
    credentials_changed_at TIMESTAMP,        -- เปลี่ยนรหัสผ่านล่าสุด: access token ที่ออกก่อนนี้ใช้ไม่ได้ (migration 009)
    google_sub VARCHAR(255),                 -- "sub" ของบัญชี Google ที่ผูกไว้ (migration 017)
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_users_username ON users(username);
CREATE INDEX IF NOT EXISTS idx_users_email ON users(email);
CREATE UNIQUE INDEX IF NOT EXISTS uq_users_google_sub ON users(google_sub);

-- รายการโปรด (favorite) ต่อผู้ใช้ที่ล็อกอิน — ผูก user_id กับ product_id
CREATE TABLE IF NOT EXISTS favorites (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    product_id INTEGER NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_favorites_user_product UNIQUE (user_id, product_id)
);

CREATE INDEX IF NOT EXISTS idx_favorites_user_id ON favorites(user_id);

-- รหัสยืนยัน 6 หลักทุกงาน (ดู database/migrations/008 และ 009): purpose แยกงาน รหัสข้ามงานใช้ไม่ได้
-- code_hash = HMAC-SHA256 ของรหัส, อายุ 5 นาที, ผิดได้ 5 ครั้ง; ยืนยันแล้วออก action token (เก็บ hash) อายุ 10 นาที ใช้ครั้งเดียว
CREATE TABLE IF NOT EXISTS verification_code (
    id                     BIGSERIAL PRIMARY KEY,
    user_id                BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    purpose                VARCHAR(30) NOT NULL DEFAULT 'PASSWORD_RESET', -- PASSWORD_RESET / PASSWORD_CHANGE / EMAIL_CHANGE
    target_email           VARCHAR(100),                                  -- อีเมลใหม่ (EMAIL_CHANGE)
    code_hash              VARCHAR(64) NOT NULL,
    expires_at             TIMESTAMP NOT NULL,
    attempts               INT NOT NULL DEFAULT 0,
    used                   BOOLEAN NOT NULL DEFAULT FALSE,
    reset_token_hash       VARCHAR(64) UNIQUE,
    reset_token_expires_at TIMESTAMP,
    reset_token_used       BOOLEAN NOT NULL DEFAULT FALSE,
    created_at             TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_verification_code_user_created ON verification_code(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_verification_code_user_purpose ON verification_code(user_id, purpose, created_at DESC);

-- refresh token สำหรับ "Remember me" (ดู database/migrations/007_create_refresh_token.sql) — เก็บแค่ SHA-256 hash
CREATE TABLE IF NOT EXISTS refresh_token (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    remember_me BOOLEAN NOT NULL,
    expires_at  TIMESTAMP NOT NULL,
    revoked     BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_refresh_token_user_id ON refresh_token(user_id);

-- ตารางหมวดหมู่แบบลำดับชั้น (root groups + leaf categories) ไม่แก้ตาราง products เดิม
-- บทสนทนากับ AI แนะนำสินค้า (อ่านย้อนหลังจากหน้า /history) — รายละเอียดดู migrations/016_ai_chat_history.sql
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
    products    TEXT,                          -- สินค้าที่แนะนำ ณ ตอนนั้น (JSON)
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ai_chat_message_chat ON ai_chat_message(chat_id, id);

-- ประวัติการค้นหา/เข้าชม (หน้า /history) — รายละเอียดดู migrations/010_user_activity.sql
CREATE TABLE IF NOT EXISTS user_activity (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type          VARCHAR(10) NOT NULL CHECK (type IN ('SEARCH', 'VIEW')),
    source        VARCHAR(20) NOT NULL,
    query_text    VARCHAR(500),
    product_id    INT REFERENCES products(id) ON DELETE SET NULL,
    product_name  TEXT,
    category      TEXT,
    price         NUMERIC(12, 2),
    budget_min    NUMERIC(12, 2),
    budget_max    NUMERIC(12, 2),
    compare_ids   VARCHAR(100),                -- รหัสสินค้าที่เปรียบเทียบ "12,5,40" (source COMPARE — migration 013)
    chat_id       BIGINT REFERENCES ai_chat(id) ON DELETE CASCADE,  -- แชท AI ที่มาของการค้นหา (migration 016)
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_user_activity_user_created ON user_activity(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_user_activity_chat ON user_activity(chat_id);

CREATE TABLE IF NOT EXISTS category_group (
    id            BIGSERIAL PRIMARY KEY,
    name          TEXT NOT NULL,
    icon          TEXT,
    parent_id     BIGINT REFERENCES category_group(id),
    category_key  TEXT,
    sort_order    INT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_category_group_parent_id ON category_group(parent_id);

-- Seed ตาม database/migrations/001_create_category_group.sql (ข้อมูลจริงจาก products.category)
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM category_group) THEN
        INSERT INTO category_group (id, name, icon, parent_id, category_key, sort_order) VALUES
            (1, 'อุปกรณ์ทั้งหมด', NULL, NULL, NULL, 1),
            (2, 'คอมพิวเตอร์เซ็ต', NULL, NULL, NULL, 2);

        PERFORM setval(pg_get_serial_sequence('category_group', 'id'), 2);

        INSERT INTO category_group (name, icon, parent_id, category_key, sort_order) VALUES
            ('อุปกรณ์เสริม', NULL, 1, 'Accessories', 1),
            ('ฮาร์ดแวร์คอมพิวเตอร์', NULL, 1, 'Computer Hardware', 2),
            ('หูฟัง', NULL, 1, 'Headphone', 3),
            ('คีย์บอร์ด', NULL, 1, 'Keyboard', 4),
            ('จอมอนิเตอร์', NULL, 1, 'Monitor', 5),
            ('เมาส์', NULL, 1, 'Mouse', 6),
            ('แผ่นรองเมาส์', NULL, 1, 'Mouse Pad', 7),
            ('โน้ตบุ๊ค', NULL, 1, 'Notebook', 8),
            ('ปริ้นเตอร์', NULL, 1, 'Printer', 9),
            ('ลำโพง', NULL, 1, 'Speaker', 10),
            ('คอมพิวเตอร์เซ็ต', NULL, 2, 'Computer Set,Computer / PC', 1);
    END IF;
END $$;

-- เมนูหมวดหมู่ของหน้า /category (แยกจาก category_group ที่ AI ใช้) — ดู migrations/011_category_menu.sql และ 012 (หมวดเดี่ยว)
CREATE TABLE IF NOT EXISTS category_menu (
    id            BIGSERIAL PRIMARY KEY,
    name          TEXT NOT NULL,
    icon          TEXT,
    slug          TEXT UNIQUE,
    parent_id     BIGINT REFERENCES category_menu(id) ON DELETE CASCADE,
    category_key  TEXT,
    sort_order    INT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_category_menu_parent_id ON category_menu(parent_id);

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM category_menu) THEN
        INSERT INTO category_menu (id, name, icon, slug, parent_id, category_key, sort_order) VALUES
            (1, 'อุปกรณ์ทั้งหมด', 'grid_view', NULL, NULL, NULL, 1),
            (2, 'คอมพิวเตอร์เซ็ต', 'desktop_windows', NULL, NULL, NULL, 2),
            (3, 'แท็บเล็ต', 'tablet_android', NULL, NULL, NULL, 3);

        INSERT INTO category_menu (id, name, icon, slug, parent_id, category_key, sort_order) VALUES
            (41, 'อุปกรณ์เสริม', 'cable', 'accessories', 1, 'Accessories', 1),
            (42, 'ฮาร์ดแวร์คอมพิวเตอร์', 'memory', 'computer-hardware', 1, 'Computer Hardware', 2),
            (43, 'หูฟัง', 'headphones', 'headphone', 1, 'Headphone', 3),
            (44, 'คีย์บอร์ด', 'keyboard', 'keyboard', 1, 'Keyboard', 4),
            (45, 'จอมอนิเตอร์', 'monitor', 'monitor', 1, 'Monitor', 5),
            (46, 'เมาส์', 'mouse', 'mouse', 1, 'Mouse', 6),
            (47, 'แผ่นรองเมาส์', 'rectangle', 'mouse-pad', 1, 'Mouse Pad', 7),
            (48, 'โน้ตบุ๊ก', 'laptop_chromebook', 'notebook', 1, 'Notebook', 8),
            (49, 'ปริ้นเตอร์', 'print', 'printer', 1, 'Printer', 9),
            (50, 'ลำโพง', 'speaker', 'speaker', 1, 'Speaker', 10),
            (21, 'คอมพิวเตอร์เซ็ต', 'desktop_windows', 'computer-set', 2, 'Computer Set,Computer / PC', 1),
            (31, 'แท็บเล็ต', 'tablet_android', 'tablet', 3, 'Tablet', 1);

        PERFORM setval(pg_get_serial_sequence('category_menu', 'id'), 100);
    END IF;
END $$;
