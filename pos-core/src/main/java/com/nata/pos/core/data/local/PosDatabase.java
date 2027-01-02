package com.nata.pos.core.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.nata.pos.core.data.local.dao.KasbonDao;
import com.nata.pos.core.data.local.dao.LocalSettingDao;
import com.nata.pos.core.data.local.dao.ProductDao;
import com.nata.pos.core.data.local.dao.StockLogDao;
import com.nata.pos.core.data.local.dao.StoreDao;
import com.nata.pos.core.data.local.dao.SyncQueueDao;
import com.nata.pos.core.data.local.dao.TransactionDao;
import com.nata.pos.core.data.local.dao.UserDao;
import com.nata.pos.core.data.local.entity.KasbonPaymentEntity;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;
import com.nata.pos.core.data.local.entity.LocalSettingEntity;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.SyncQueueEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.entity.UserEntity;

/**
 * Database SQLite Lokal Optimal untuk Android Java:
 * <b>AndroidX Room + SQLite WAL + Virtual Table FTS4 ({@code products_fts}, {@code unicode61})
 * + 4 Trigger Sinkronisasi + Partial Unique Index Barcode Aktif</b>.
 *
 * <p>Catatan teknis Android Native: {@code FTS4} tersedia bawaan di 100% perangkat Android
 * (API 26–36+) melalui {@code libsqlite.so} sistem tanpa menambah ukuran APK (berbeda dengan
 * {@code FTS5} yang tidak selalu aktif pada SQLite bawaan OEM Android).
 *
 * <p>Menerapkan 100% skema ERD v3 NATA POS:
 * <ul>
 *   <li>11 tabel relasional dengan Primary Key UUID v4 &amp; Foreign Key aktif</li>
 *   <li>Nominal uang {@code long} (64-bit INTEGER), stok {@code int} (satuan dasar)</li>
 *   <li>Partial unique index barcode aktif ({@code WHERE barcode IS NOT NULL AND is_archived = 0})</li>
 *   <li>FTS4 {@code unicode61} untuk pencarian autocomplete &lt; 100ms</li>
 * </ul>
 */
@Database(
        entities = {
            StoreEntity.class,
            UserEntity.class,
            ProductEntity.class,
            ProductUnitEntity.class,
            TransactionEntity.class,
            TransactionItemEntity.class,
            KasbonRecordEntity.class,
            KasbonPaymentEntity.class,
            StockPriceLogEntity.class,
            SyncQueueEntity.class,
            LocalSettingEntity.class
        },
        version = PosDatabase.SCHEMA_VERSION,
        exportSchema = true)
public abstract class PosDatabase extends RoomDatabase {
    public static final int SCHEMA_VERSION = 4;
    public static final String DATABASE_NAME = "nata_pos_java.db";

    /**
     * Migrasi eksplisit non-destruktif v3 -> v4: menambah kolom foto produk opsional.
     *
     * <p>Partial unique index {@code idx_products_barcode_active} dibuat lewat {@link Callback}
     * (bukan anotasi {@code @Entity}) sehingga harus dihapus sementara sebelum validasi skema
     * Room pasca-migrasi berjalan, lalu langsung dibuat ulang oleh {@code Callback.onOpen()}.
     */
    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("DROP INDEX IF EXISTS idx_products_barcode_active");
            if (!hasColumn(db, "products", "photo_path")) {
                db.execSQL("ALTER TABLE products ADD COLUMN photo_path TEXT");
            }
        }
    };

    private static boolean hasColumn(
            @NonNull SupportSQLiteDatabase db,
            @NonNull String tableName,
            @NonNull String columnName) {
        try (android.database.Cursor c = db.query("PRAGMA table_info(" + tableName + ")")) {
            int nameIdx = c.getColumnIndex("name");
            while (c.moveToNext()) {
                if (nameIdx >= 0 && columnName.equalsIgnoreCase(c.getString(nameIdx))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static volatile PosDatabase instance;

    public abstract StoreDao storeDao();
    public abstract UserDao userDao();
    public abstract ProductDao productDao();
    public abstract TransactionDao transactionDao();
    public abstract KasbonDao kasbonDao();
    public abstract StockLogDao stockLogDao();
    public abstract SyncQueueDao syncQueueDao();
    public abstract LocalSettingDao localSettingDao();

    @NonNull
    public static PosDatabase getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (PosDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    PosDatabase.class,
                                    DATABASE_NAME)
                            .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                            .addMigrations(MIGRATION_3_4)
                            .addCallback(createSchemaCallback())
                            .build();
                }
            }
        }
        return instance;
    }

    /**
     * Helper khusus unit test / Robolectric / instrumented test memakai database in-memory.
     */
    @NonNull
    public static PosDatabase createInMemory(@NonNull Context context) {
        return Room.inMemoryDatabaseBuilder(context.getApplicationContext(), PosDatabase.class)
                .allowMainThreadQueries()
                .addCallback(createSchemaCallback())
                .build();
    }

    /**
     * Helper pengujian migrasi file-backed memakai konfigurasi migrasi & callback yang sama dengan produksi.
     */
    @NonNull
    public static PosDatabase openForTest(@NonNull Context context, @NonNull String dbName) {
        return Room.databaseBuilder(context.getApplicationContext(), PosDatabase.class, dbName)
                .allowMainThreadQueries()
                .addMigrations(MIGRATION_3_4)
                .addCallback(createSchemaCallback())
                .build();
    }

    @NonNull
    private static Callback createSchemaCallback() {
        return new Callback() {
            @Override
            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                super.onCreate(db);
                applyIndexesAndFts4(db);
            }

            @Override
            public void onOpen(@NonNull SupportSQLiteDatabase db) {
                super.onOpen(db);
                db.execSQL("PRAGMA foreign_keys = ON;");
                try (android.database.Cursor c = db.query("PRAGMA busy_timeout = 5000;")) {
                    c.moveToFirst();
                }
                // Pastikan FTS4 & trigger selalu ada meskipun dibuka ulang
                applyIndexesAndFts4(db);
            }
        };
    }

    private static void applyIndexesAndFts4(@NonNull SupportSQLiteDatabase db) {
        // Partial unique index barcode aktif: produk yang diarsipkan membebaskan barcode-nya
        db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS idx_products_barcode_active "
                        + "ON products(store_id, barcode) "
                        + "WHERE barcode IS NOT NULL AND is_archived = 0;");

        // Virtual Table FTS4 (unicode61) native Android untuk pencarian autocomplete < 100ms
        db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS products_fts USING fts4("
                        + "product_id, "
                        + "name, "
                        + "barcode, "
                        + "category, "
                        + "notindexed=product_id, "
                        + "tokenize=unicode61"
                        + ");");

        // Trigger 1: Insert produk aktif -> indeks otomatis ke products_fts (ikat docid = rowid agar DELETE O(log N))
        db.execSQL("DROP TRIGGER IF EXISTS trg_products_fts_ai;");
        db.execSQL(
                "CREATE TRIGGER trg_products_fts_ai "
                        + "AFTER INSERT ON products "
                        + "WHEN NEW.is_archived = 0 "
                        + "BEGIN "
                        + "  INSERT INTO products_fts(docid, product_id, name, barcode, category) "
                        + "  VALUES (NEW.rowid, NEW.product_id, NEW.name, COALESCE(NEW.barcode, ''), NEW.category); "
                        + "END;");

        // Trigger 2: Update kolom pencarian atau restore arsip -> perbarui entri products_fts tanpa churn saat stok/harga berubah
        db.execSQL("DROP TRIGGER IF EXISTS trg_products_fts_au_active;");
        db.execSQL(
                "CREATE TRIGGER trg_products_fts_au_active "
                        + "AFTER UPDATE OF name, barcode, category, is_archived ON products "
                        + "WHEN NEW.is_archived = 0 AND ("
                        + "  OLD.is_archived = 1 "
                        + "  OR OLD.name != NEW.name "
                        + "  OR COALESCE(OLD.barcode, '') != COALESCE(NEW.barcode, '') "
                        + "  OR OLD.category != NEW.category"
                        + ") "
                        + "BEGIN "
                        + "  DELETE FROM products_fts WHERE docid = OLD.rowid; "
                        + "  INSERT INTO products_fts(docid, product_id, name, barcode, category) "
                        + "  VALUES (NEW.rowid, NEW.product_id, NEW.name, COALESCE(NEW.barcode, ''), NEW.category); "
                        + "END;");

        // Trigger 3: Soft-delete produk (is_archived = 1) -> hapus dari products_fts via docid O(log N)
        db.execSQL("DROP TRIGGER IF EXISTS trg_products_fts_au_archived;");
        db.execSQL(
                "CREATE TRIGGER trg_products_fts_au_archived "
                        + "AFTER UPDATE OF is_archived ON products "
                        + "WHEN NEW.is_archived = 1 AND OLD.is_archived = 0 "
                        + "BEGIN "
                        + "  DELETE FROM products_fts WHERE docid = OLD.rowid; "
                        + "END;");

        // Trigger 4: Pembersihan FTS4 via docid O(log N) saat delete fisik (mencegah freeze O(N^2) saat restore/reset)
        db.execSQL("DROP TRIGGER IF EXISTS trg_products_fts_ad;");
        db.execSQL(
                "CREATE TRIGGER trg_products_fts_ad "
                        + "AFTER DELETE ON products "
                        + "BEGIN "
                        + "  DELETE FROM products_fts WHERE docid = OLD.rowid; "
                        + "END;");

        // Sinkronisasi mandiri bila DB lama dibuka pertama kali dengan docid FTS4 belum sejajar rowid
        try (android.database.Cursor c = db.query(
                "SELECT 1 FROM products p "
                        + "LEFT JOIN products_fts f ON f.docid = p.rowid AND f.product_id = p.product_id "
                        + "WHERE p.is_archived = 0 AND f.docid IS NULL LIMIT 1")) {
            if (c.moveToFirst()) {
                db.execSQL("DELETE FROM products_fts;");
                db.execSQL(
                        "INSERT INTO products_fts(docid, product_id, name, barcode, category) "
                                + "SELECT rowid, product_id, name, COALESCE(barcode, ''), category "
                                + "FROM products WHERE is_archived = 0;");
            }
        }
    }
}
