CREATE_TABLE_SQL = """
CREATE TABLE IF NOT EXISTS products (
    id                SERIAL PRIMARY KEY,
    category          TEXT NOT NULL,
    brand             TEXT,
    product_name      TEXT NOT NULL,
    specification     TEXT,
    price_min         NUMERIC,
    price_max         NUMERIC,
    url               TEXT UNIQUE NOT NULL,
    image             TEXT,
    scrape_datetime   TIMESTAMP,
    source            TEXT,
    created_at        TIMESTAMP DEFAULT NOW(),
    updated_at        TIMESTAMP DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_products_category ON products(category);
CREATE INDEX IF NOT EXISTS idx_products_brand    ON products(brand);
CREATE INDEX IF NOT EXISTS idx_products_source   ON products(source);
"""