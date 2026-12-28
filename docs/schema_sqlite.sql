-- ============================================================================
-- NATA POS — SKEMA DATABASE SQLITE OPTIMAL (VERSI 3) UNTUK ANDROID JAVA (ROOM)
-- Engine : SQLite 3 + WAL Mode + PRAGMA foreign_keys = ON + Native FTS4 (unicode61)
-- Standar: UUID v4 PK, INTEGER 64-bit (long) untuk Rupiah, Soft-Delete Produk,
--          No Hard-Delete Transaksi, HPP Snapshot, & 4 Trigger Sinkronisasi FTS4
-- ============================================================================

PRAGMA foreign_keys = ON;
PRAGMA journal_mode = WAL;

-- 1. Tabel Profil Toko & Konfigurasi Struk
CREATE TABLE IF NOT EXISTS stores (
    store_id            TEXT NOT NULL PRIMARY KEY,
    store_name          TEXT NOT NULL,
    address             TEXT NOT NULL DEFAULT '',
    phone               TEXT NOT NULL DEFAULT '',
    logo_path           TEXT,
    qris_image_path     TEXT,
    plan_type           TEXT NOT NULL DEFAULT 'FREE',        -- FREE | PRO
    cloud_account_email TEXT,
    receipt_header      TEXT NOT NULL DEFAULT '',
    receipt_footer      TEXT NOT NULL DEFAULT 'Terima kasih telah berbelanja!',
    paper_size          INTEGER NOT NULL DEFAULT 58,         -- 58 | 80
    min_stock_default   INTEGER NOT NULL DEFAULT 5,
    device_code         TEXT NOT NULL DEFAULT 'D1',
    updated_at          TEXT NOT NULL DEFAULT ''
);

-- 2. Tabel Pengguna (2 Role: MASTER & KASIR, PIN 4 Digit Salted SHA-256)
CREATE TABLE IF NOT EXISTS users (
    user_id         TEXT NOT NULL PRIMARY KEY,
    store_id        TEXT NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    full_name       TEXT NOT NULL,
    role            TEXT NOT NULL,                           -- MASTER | KASIR
    pin_hash        TEXT NOT NULL,
    pin_salt        TEXT NOT NULL,
    is_active       INTEGER NOT NULL DEFAULT 1,
    failed_attempts INTEGER NOT NULL DEFAULT 0,
    locked_until    TEXT,
    device_id       TEXT,
    last_login_at   TEXT,
    updated_at      TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_users_store_role ON users(store_id, role, is_active);

-- 3. Tabel Katalog Produk (Soft-Delete is_archived, Harga Rupiah INTEGER 64-bit)
CREATE TABLE IF NOT EXISTS products (
    product_id   TEXT NOT NULL PRIMARY KEY,
    store_id     TEXT NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    barcode      TEXT,
    name         TEXT NOT NULL,
    category     TEXT NOT NULL DEFAULT 'Umum',
    base_unit    TEXT NOT NULL DEFAULT 'Pcs',
    cost_price   INTEGER NOT NULL,                           -- HPP per satuan dasar (Rp)
    sell_price   INTEGER NOT NULL,                           -- Harga jual ecer (Rp)
    stock_qty    INTEGER NOT NULL DEFAULT 0,                 -- Stok dalam satuan dasar
    min_stock    INTEGER NOT NULL DEFAULT 5,
    expired_date TEXT,                                       -- YYYY-MM-DD (opsional)
    is_archived  INTEGER NOT NULL DEFAULT 0,                 -- Soft-delete flag
    archived_at  TEXT,
    sync_status  TEXT NOT NULL DEFAULT 'SYNCED',
    updated_at   TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_products_store_archived
    ON products(store_id, is_archived, name);

-- Partial Unique Index: barcode unik hanya untuk produk aktif (arsip membebaskan barcode)
CREATE UNIQUE INDEX IF NOT EXISTS idx_products_barcode_active
    ON products(store_id, barcode)
    WHERE barcode IS NOT NULL AND is_archived = 0;

-- 4. Tabel Multi-Satuan Produk (Ecer, Renceng, Pak, Dus)
CREATE TABLE IF NOT EXISTS product_units (
    unit_id        TEXT NOT NULL PRIMARY KEY,
    product_id     TEXT NOT NULL REFERENCES products(product_id) ON DELETE CASCADE,
    unit_name      TEXT NOT NULL,
    conversion_qty INTEGER NOT NULL,                         -- 1 untuk satuan dasar, >= 2 grosir
    unit_price     INTEGER NOT NULL,
    is_base        INTEGER NOT NULL DEFAULT 0,
    updated_at     TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_product_units_product ON product_units(product_id);

-- 5. Tabel Header Transaksi (DILARANG Hard-Delete; hanya VOID oleh Master)
CREATE TABLE IF NOT EXISTS transactions (
    trx_id          TEXT NOT NULL PRIMARY KEY,
    store_id        TEXT NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    invoice_no      TEXT NOT NULL,                           -- NATA-D1-YYMMDD-0001
    cashier_id      TEXT NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    trx_date        TEXT NOT NULL,                           -- ISO-8601 UTC
    subtotal        INTEGER NOT NULL,
    discount_amount INTEGER NOT NULL DEFAULT 0,
    total_amount    INTEGER NOT NULL,
    paid_amount     INTEGER NOT NULL,
    change_amount   INTEGER NOT NULL DEFAULT 0,
    payment_method  TEXT NOT NULL,                           -- TUNAI | TRANSFER | QRIS | KASBON
    status          TEXT NOT NULL DEFAULT 'COMPLETED',       -- COMPLETED | VOID
    void_reason     TEXT,
    void_by_user_id TEXT REFERENCES users(user_id) ON DELETE RESTRICT,
    void_at         TEXT,
    sync_status     TEXT NOT NULL DEFAULT 'SYNCED',
    updated_at      TEXT NOT NULL DEFAULT ''
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_trx_store_invoice_unique ON transactions(store_id, invoice_no);
CREATE INDEX IF NOT EXISTS idx_trx_store_date ON transactions(store_id, trx_date, status);
CREATE INDEX IF NOT EXISTS idx_trx_cashier ON transactions(cashier_id);
CREATE INDEX IF NOT EXISTS idx_trx_void_by ON transactions(void_by_user_id);

-- 6. Tabel Rincian Item Transaksi (Dengan Snapshot Harga Jual & HPP)
CREATE TABLE IF NOT EXISTS transaction_items (
    item_id                 TEXT NOT NULL PRIMARY KEY,
    trx_id                  TEXT NOT NULL REFERENCES transactions(trx_id) ON DELETE RESTRICT,
    product_id              TEXT NOT NULL REFERENCES products(product_id) ON DELETE RESTRICT,
    product_name_snapshot   TEXT NOT NULL,
    unit_name_snapshot      TEXT NOT NULL,
    conversion_qty_snapshot INTEGER NOT NULL,
    qty                     INTEGER NOT NULL,
    sell_price_snapshot     INTEGER NOT NULL,
    cost_price_snapshot     INTEGER NOT NULL,                -- HPP x conversion_qty saat checkout
    item_discount           INTEGER NOT NULL DEFAULT 0,
    line_subtotal           INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_trx_items_trx ON transaction_items(trx_id);
CREATE INDEX IF NOT EXISTS idx_trx_items_product ON transaction_items(product_id);

-- 7. Tabel Catatan Piutang Kasbon Pelanggan (1-to-1 terhadap Transaksi)
CREATE TABLE IF NOT EXISTS kasbon_records (
    kasbon_id        TEXT NOT NULL PRIMARY KEY,
    store_id         TEXT NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    trx_id           TEXT NOT NULL REFERENCES transactions(trx_id) ON DELETE RESTRICT,
    customer_name    TEXT NOT NULL,
    customer_phone   TEXT,
    customer_address TEXT,
    total_debt       INTEGER NOT NULL,
    paid_debt        INTEGER NOT NULL DEFAULT 0,
    status           TEXT NOT NULL DEFAULT 'BELUM_LUNAS',    -- BELUM_LUNAS | LUNAS | VOID
    sync_status      TEXT NOT NULL DEFAULT 'SYNCED',
    updated_at       TEXT NOT NULL DEFAULT ''
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_kasbon_trx_unique ON kasbon_records(trx_id);
CREATE INDEX IF NOT EXISTS idx_kasbon_store_status ON kasbon_records(store_id, status, updated_at);

-- 8. Tabel Cicilan / Pelunasan Kasbon
CREATE TABLE IF NOT EXISTS kasbon_payments (
    payment_id          TEXT NOT NULL PRIMARY KEY,
    kasbon_id           TEXT NOT NULL REFERENCES kasbon_records(kasbon_id) ON DELETE RESTRICT,
    store_id            TEXT NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    amount              INTEGER NOT NULL,
    payment_method      TEXT NOT NULL,                       -- TUNAI | TRANSFER | QRIS
    received_by_user_id TEXT NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    paid_at             TEXT NOT NULL DEFAULT '',
    note                TEXT,
    sync_status         TEXT NOT NULL DEFAULT 'SYNCED'
);
CREATE INDEX IF NOT EXISTS idx_kasbon_pay_kasbon ON kasbon_payments(kasbon_id, paid_at);
CREATE INDEX IF NOT EXISTS idx_kasbon_pay_store ON kasbon_payments(store_id);
CREATE INDEX IF NOT EXISTS idx_kasbon_pay_receiver ON kasbon_payments(received_by_user_id);

-- 9. Tabel Audit Log Stok & Perubahan Harga (BR-02: Master & Kasir)
CREATE TABLE IF NOT EXISTS stock_price_logs (
    log_id        TEXT NOT NULL PRIMARY KEY,
    store_id      TEXT NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    product_id    TEXT NOT NULL REFERENCES products(product_id) ON DELETE RESTRICT,
    actor_user_id TEXT NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    actor_role    TEXT NOT NULL,
    action_type   TEXT NOT NULL,                             -- RESTOCK | PRICE_UPDATE | RETUR | SALE | VOID_RESTORE
    stock_delta   INTEGER NOT NULL DEFAULT 0,
    old_value     INTEGER NOT NULL DEFAULT 0,
    new_value     INTEGER NOT NULL DEFAULT 0,
    note          TEXT NOT NULL DEFAULT '',
    created_at    TEXT NOT NULL DEFAULT '',
    sync_status   TEXT NOT NULL DEFAULT 'SYNCED'
);
CREATE INDEX IF NOT EXISTS idx_logs_store_action_date ON stock_price_logs(store_id, action_type, created_at);
CREATE INDEX IF NOT EXISTS idx_logs_product ON stock_price_logs(product_id);
CREATE INDEX IF NOT EXISTS idx_logs_actor ON stock_price_logs(actor_user_id);

-- 10. Tabel Antrean Sinkronisasi Outbox (FIFO, Siap Cloud Sync Multi-Device)
CREATE TABLE IF NOT EXISTS sync_queue (
    queue_id     TEXT NOT NULL PRIMARY KEY,
    entity_type  TEXT NOT NULL,
    entity_id    TEXT NOT NULL,
    operation    TEXT NOT NULL,                              -- UPSERT | DELTA
    payload_json TEXT NOT NULL,                              -- JSON payload
    retry_count  INTEGER NOT NULL DEFAULT 0,
    last_error   TEXT,
    status       TEXT NOT NULL DEFAULT 'PENDING',            -- PENDING | SYNCING | FAILED
    created_at   TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_sync_queue_fifo ON sync_queue(created_at, status);

-- 11. Tabel Pengaturan Lokal Perangkat
CREATE TABLE IF NOT EXISTS local_settings (
    setting_key   TEXT NOT NULL PRIMARY KEY,
    setting_value TEXT NOT NULL,
    updated_at    TEXT NOT NULL DEFAULT ''
);

-- ============================================================================
-- VIRTUAL TABLE FTS4 (NATIVE ANDROID) & 4 TRIGGER SINKRONISASI (< 100ms)
-- Catatan: FTS4 tersedia bawaan di 100% libsqlite.so Android (API 26-36+)
-- tanpa menambah binary .so eksternal.
-- ============================================================================
CREATE VIRTUAL TABLE IF NOT EXISTS products_fts USING fts4(
    product_id,
    name,
    barcode,
    category,
    notindexed=product_id,
    tokenize=unicode61
);

CREATE TRIGGER IF NOT EXISTS trg_products_fts_ai
AFTER INSERT ON products
WHEN NEW.is_archived = 0
BEGIN
    INSERT INTO products_fts(product_id, name, barcode, category)
    VALUES (NEW.product_id, NEW.name, COALESCE(NEW.barcode, ''), NEW.category);
END;

CREATE TRIGGER IF NOT EXISTS trg_products_fts_au_active
AFTER UPDATE OF name, barcode, category, is_archived ON products
WHEN NEW.is_archived = 0
BEGIN
    DELETE FROM products_fts WHERE product_id = OLD.product_id;
    INSERT INTO products_fts(product_id, name, barcode, category)
    VALUES (NEW.product_id, NEW.name, COALESCE(NEW.barcode, ''), NEW.category);
END;

CREATE TRIGGER IF NOT EXISTS trg_products_fts_au_archived
AFTER UPDATE OF is_archived ON products
WHEN NEW.is_archived = 1
BEGIN
    DELETE FROM products_fts WHERE product_id = OLD.product_id;
END;

CREATE TRIGGER IF NOT EXISTS trg_products_fts_ad
AFTER DELETE ON products
BEGIN
    DELETE FROM products_fts WHERE product_id = OLD.product_id;
END;
