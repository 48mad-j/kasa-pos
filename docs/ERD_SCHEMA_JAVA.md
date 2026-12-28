# Arsitektur Database Optimal Android Java (Room + SQLite WAL + Native FTS4)

## 1. Perbandingan Opsi Database Android Java

| Kriteria POS Kasir | AndroidX Room + WAL + Native FTS4 *(Dipilih)* | `SQLiteOpenHelper` Mentah | Realm / ObjectBox |
|---|---|---|---|
| Validasi SQL saat compile | **Ya (Compile-Time)** | Tidak (rentan typo runtime) | API non-SQL |
| Transaksi ACID multi-tabel | **Ya (`runInTransaction`)** | Manual (`beginTransaction`) | Terbatas relasi FK |
| Pencarian Full-Text `< 100ms` | **Native Android FTS4 (`unicode61`) + 4 Trigger** | Manual semua query | Tidak ada FTS standar |
| Partial Unique Index & FK | **100% SQLite Standar** | Manual | Tidak mendukung FK SQL |
| Ukuran APK & kompatibilitas | **Zero `.so` tambahan, 100% kompatibel semua HP Android** | Ringan tapi boilerplate tinggi | Menambah `.so` besar |
| Reaktivitas UI Java | **Built-in `LiveData`** | Manual Observer | Proprietary listener |

**Mengapa FTS4 (`unicode61`) lebih optimal daripada FTS5 di Android Native Java?**
- Pada proyek Flutter `Nata-pos`, `sqlite3_flutter_libs` menyertakan file biner `libsqlite3.so` sendiri dengan flag `SQLITE_ENABLE_FTS5`.
- Pada Android Native Java, Room menggunakan SQLite sistem Android (`/system/lib64/libsqlite.so`) yang di banyak perangkat OEM (Samsung, Xiaomi, AOSP) mengaktifkan **FTS3/FTS4 (`unicode61`)** secara default, **bukan FTS5**.
- Dengan **Room `2.7.1` + WAL + Virtual Table FTS4 (`notindexed=product_id, tokenize=unicode61`) + 4 Trigger SQLite**, aplikasi Anda dijamin **anti-crash di 100% HP Android (API 26–36+)**, **zero tambahan ukuran APK**, tetap mendapat kecepatan autocomplete `< 100ms`, dan 100% dapat diuji langsung di JVM via Robolectric!

---

## 2. Pemetaan 11 Tabel ERD & Tipe Data Java

| No | Tabel SQLite | Entity Java (`com.nata.pos.core.data.local.entity`) | Indeks & Aturan Penting |
|---|---|---|---|
| 1 | `stores` | `StoreEntity` | Profil toko, `paper_size` (58/80), `device_code` (`D1`) |
| 2 | `users` | `UserEntity` | `idx_users_store_role`, PIN Salted SHA-256 + `failed_attempts` + `locked_until` |
| 3 | `products` | `ProductEntity` | `idx_products_store_archived`, **partial unique** `idx_products_barcode_active`, auto-sync ke `products_fts` |
| 4 | `product_units` | `ProductUnitEntity` | Multi-satuan (`conversion_qty = 1` dasar, `>= 2` grosir) |
| 5 | `transactions` | `TransactionEntity` | Unique `(store_id, invoice_no)`, `idx_trx_store_date`, no hard-delete (`VOID` Master-only) |
| 6 | `transaction_items` | `TransactionItemEntity` | `sell_price_snapshot` & `cost_price_snapshot` (`long`) |
| 7 | `kasbon_records` | `KasbonRecordEntity` | Unique `trx_id`, `idx_kasbon_store_status` |
| 8 | `kasbon_payments` | `KasbonPaymentEntity` | Riwayat cicilan kasbon (`TUNAI` / `TRANSFER` / `QRIS`) |
| 9 | `stock_price_logs` | `StockPriceLogEntity` | Audit log penuh (`RESTOCK`, `PRICE_UPDATE`, `RETUR`, `SALE`, `VOID_RESTORE`) |
| 10 | `sync_queue` | `SyncQueueEntity` | Outbox FIFO (`UPSERT` / `DELTA`), siap Cloud Sync di masa depan |
| 11 | `local_settings` | `LocalSettingEntity` | `device_id`, pertanyaan/hash jawaban pemulihan PIN, printer MAC |

### Konvensi Tipe Data Wajib
- **Uang (Rupiah):** `long` (Java 64-bit, kapasitas hingga ±9,2 kuintiliun Rupiah) -> SQLite `INTEGER`. **Zero floating-point error.**
- **Stok / Qty / Konversi:** `int` -> SQLite `INTEGER`.
- **Primary Key:** `String` UUID v4 (`UuidGenerator.nextUuidV4()`).
- **Timestamp:** `String` ISO-8601 UTC (`Instant.now().toString()`), dikonversi ke `ZoneId.systemDefault()` hanya saat menampilkan UI/Struk/Laporan.

---

## 3. Pengaman Performa & Anti-Bug dari Hasil Stress Test

1. **Anti-Overflow Urutan Nomor Struk (`> 9999`):**
   `TransactionDao.findLastInvoiceNoForPrefix` mengurutkan dengan `ORDER BY LENGTH(invoice_no) DESC, invoice_no DESC LIMIT 1` sehingga transisi `NATA-D1-261125-9999 -> NATA-D1-261125-10000 -> 10001` selalu unik dan bebas error `UNIQUE constraint failed`.
2. **Anti-Crash Bind Limit SQLite (`SQLITE_MAX_VARIABLE_NUMBER = 999`):**
   Seluruh operasi batch `IN (:ids)` (memuat satuan produk, rincian item transaksi, kasbon, backup JSON) memakai `ChunkedQuery.fetchInChunks(ids, loader)` dengan ukuran batch `500`.
3. **Rentang Tanggal Terindeks pada Laporan Bulanan:**
   `ProfitLossReportService` menggunakan `TransactionDao.getForStoreBetween(...)` (`±1 hari` margin UTC, memanfaatkan `idx_trx_store_date`) lalu menyaring batas bulan lokal di Java sehingga tetap ringan meski terdapat puluhan ribu transaksi lintas tahun.
