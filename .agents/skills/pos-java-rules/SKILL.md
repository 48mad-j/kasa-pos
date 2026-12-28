---
name: pos-java-rules
description: Aturan bisnis POS (Offline-First, ACID, HPP Snapshot, RBAC 2 Role), arsitektur Android Java (Room + SQLite WAL + Native FTS4), dan Design System Biru Solid untuk proyek aplikasi kasir Java Android Studio. Wajib dibaca sebelum membuat atau mengubah kode apa pun di proyek ini.
---

# Aturan Proyek Aplikasi Kasir Android Java (Porting NATA POS Core)

Setiap pengembangan fitur, perbaikan bug, perubahan database, atau pembuatan layar UI di proyek Android Java ini **WAJIB** mematuhi aturan bisnis, arsitektur database, dan standar visual di bawah ini.

---

## 1. Aturan Bisnis Inti (WAJIB DIPATUHI 100%)

1. **Offline-First Total:** Seluruh alur transaksi kasir, pencarian produk FTS4, stok, buku kasbon, laporan laba/rugi, dan cetak struk wajib berjalan **100% lokal di SQLite** tanpa ketergantungan internet.
2. **Tipe Data Uang & Stok:**
   - Seluruh nominal uang Rupiah (`costPrice`, `sellPrice`, `unitPrice`, `subtotal`, `discountAmount`, `totalAmount`, `paidAmount`, `changeAmount`, `totalDebt`, `paidDebt`, dll.) **WAJIB `long` (64-bit INTEGER)**. **DILARANG** memakai `double`, `float`, atau `BigDecimal` untuk penyimpanan SQLite.
   - Stok (`stockQty`, `minStock`, `conversionQty`, `qty`) **WAJIB `int`** dalam **satuan dasar** (`baseUnit`).
   - Seluruh Primary Key **WAJIB UUID v4** (`UuidGenerator.nextUuidV4()`), **DILARANG** memakai `AUTOINCREMENT` lokal agar siap sinkronisasi lintas perangkat.
3. **Checkout & Void 100% ACID (`db.runInTransaction`):**
   - Setiap checkout wajib berjalan dalam 1 transaksi atomik: validasi stok lintas satuan -> generate `invoice_no` anti-bentrok & anti-overflow (`> 9999`) -> simpan `transactions` (`COMPLETED`) & `transaction_items` (HPP Snapshot) -> potong `products.stock_qty` (`qty * conversionQty`) -> catat `stock_price_logs` (`SALE`) -> buat `kasbon_records` jika metode `KASBON`.
   - **DILARANG Hard-Delete Transaksi & Produk:**
     - Transaksi hanya boleh dibatalkan menjadi status `VOID` oleh **Role Master** (alasan minimal 5 karakter, anti-double-void, stok dikembalikan + audit log `VOID_RESTORE`, kasbon terkait menjadi `VOID`).
     - Produk hanya boleh diarsipkan (`is_archived = 1`, `archived_at` terisi) agar histori transaksi lama & FTS4 tetap bersih.
4. **HPP Snapshot & Laba Akrual:**
   - `transaction_items` wajib menyimpan `sell_price_snapshot` dan `cost_price_snapshot` (`cost_price * conversion_qty`) pada saat checkout agar perubahan harga di masa depan tidak merusak laporan laba historis.
   - Laporan Laba/Rugi berbasis **Akrual** (`COMPLETED` saja): `Laba Bersih = Omzet Kotor - Total Diskon - Total HPP Snapshot`, dengan baris terpisah **Piutang Belum Tertagih** (`kasbon_records` berstatus `BELUM_LUNAS`).
5. **Keamanan PIN & RBAC 2 Role (`MASTER` vs `KASIR`):**
   - PIN 4 digit wajib di-hash dengan **Salted SHA-256** (`PinHasher.hashPin(pin, salt)`), **DILARANG** menyimpan plaintext PIN.
   - Salah PIN **5x berturut-turut** wajib mengunci akun selama **30 detik** (`locked_until`).
   - Gunakan `RbacGuard.assertMasterAccess(...)` pada seluruh operasi sensitif: Void transaksi, Laporan Laba/Rugi, Manajemen Akun Kasir, Backup/Restore/Reset database, dan Pengaturan Toko/Struk.
   - **Audit Log Penuh (`BR-02`):** Seluruh perubahan stok & harga oleh Master maupun Kasir wajib tercatat ke `stock_price_logs`.
   - **Barcode Debounce (`FR-05`):** Scanner berkelanjutan wajib menahan barcode identik dalam jendela **2000ms** (`BarcodeDebouncer`).

---

## 2. Arsitektur Android Java & Database Optimal

- **Bahasa & Target:** Java 17, AndroidX Room `2.7.1`, `minSdk >= 26`, `compileSdk 36`.
- **Database Engine (`PosDatabase`):**
  - Mode `JournalMode.WRITE_AHEAD_LOGGING` + `PRAGMA foreign_keys = ON`.
  - Virtual Table **FTS4 Native Android** (`products_fts`, `notindexed=product_id, tokenize=unicode61`) + **4 Trigger SQLite** (`trg_products_fts_ai`, `trg_products_fts_au_active`, `trg_products_fts_au_archived`, `trg_products_fts_ad`). Jangan ganti ke `fts5` tanpa menyertakan `BundledSQLiteDriver`, karena SQLite sistem OEM Android tidak selalu mengaktifkan FTS5.
  - Partial unique index `idx_products_barcode_active` (`WHERE barcode IS NOT NULL AND is_archived = 0`) agar produk arsip membebaskan barcode-nya.
- **Anti-Crash SQLite Bind Variables:** Setiap kueri `IN (:ids)` dinamis wajib melalui `ChunkedQuery.fetchInChunks(ids, loader)` (maksimal 500 ID per batch).
- **Threading UI:** Jangan pernah memanggil DAO/Repository di Main UI Thread pada production app; gunakan `ExecutorService`, `LiveData`, atau `ViewModel`. (`allowMainThreadQueries()` hanya diizinkan pada `PosDatabase.createInMemory(context)` di unit test).

---

## 3. Design System Biru Solid (Android Material 3 XML)

- **Palet Wajib:**
  - Biru Primer Solid: `#1D63ED` (`@color/nata_primary`)
  - Biru Tekan/Gelap: `#154BB8` (`@color/nata_primary_pressed`)
  - Biru Lembut: `#EFF6FF` (`@color/nata_primary_soft`), Border: `#BFDBFE` (`@color/nata_primary_border`)
  - Latar Utama: `#F8FAFC` (`@color/nata_background`), Kartu: `#FFFFFF` (`@color/nata_surface`), Border Netral: `#E2E8F0`
  - Teks Utama: `#0F172A`, Sekunder: `#475569`, Redup: `#64748B`
  - Semantik: Sukses `#15803D`, Peringatan `#B45309`, Bahaya `#B91C1C`
- **Larangan Visual:** **DILARANG** memakai gradasi warna, bayangan/elevation berlebihan (`cardElevation="0dp"` dengan `strokeWidth="1dp"`), atau dekorasi neumorphism/glassmorphism.
- **Ergonomi & SafeArea:**
  - Wajib aktifkan `EdgeToEdge.enable(this)` dan tangani `WindowInsetsCompat.Type.systemBars()` agar header/CTA tidak tertabrak notch atau navigation bar Android 15+.
  - Target sentuh minimum tombol kasir: **`48dp – 56dp`** (`@dimen/button_primary_height`).
  - Di tablet (`sw600dp`), gunakan layout split-pane (Katalog kiri 60%, Keranjang kanan 40%).
