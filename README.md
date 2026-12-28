# NATA POS — Paket Ekspor Java Android Studio (`:pos-core` + `:app`)

Paket proyek mandiri siap pindah (**Android Studio + Gradle + Java 17**) yang mengekspor 100% aturan bisnis, skema database lokal optimal, logika kasir ACID, RBAC 2 Role, Laporan Laba/Rugi Akrual, dan Design System Biru Solid dari **NATA POS** ke ekosistem **Android Native Java**.

Folder ini sengaja diletakkan di luar proyek Flutter `Nata-pos` agar Anda bisa:
1. **Membukanya langsung di Android Studio** sebagai proyek baru yang langsung bisa di-build & dijalankan (`:app`).
2. **Menempelkan modul `:pos-core`** (Android Library) langsung ke proyek aplikasi kasir Java Anda yang sudah ada tanpa perlu menulis ulang logika kasir, database, atau aturan bisnis.

---

## 1. Pilihan Skema Database Paling Optimal untuk Android Java

Skema yang dipilih dan diimplementasikan di `:pos-core` adalah:
**AndroidX Room (`2.7.1`) + SQLite WAL (`WRITE_AHEAD_LOGGING`) + Virtual Table FTS4 Native Android (`products_fts`, tokenizer `unicode61`) + 4 Trigger Sinkronisasi Otomatis + Partial Unique Index Barcode Aktif.**

Mengapa ini pilihan paling optimal untuk Android Java POS (dibanding `SQLiteOpenHelper` mentah, FTS5 yang butuh `.so` tambahan di Android OEM, atau ORM lama seperti Realm/ObjectBox)?
- **Validasi SQL saat compile-time:** Kesalahan nama kolom/tabel langsung ketahuan saat build Gradle (bukan crash di kasir saat runtime).
- **ACID Transaction native (`db.runInTransaction`):** Checkout multi-satuan, potong stok, simpan HPP Snapshot, catat audit log, dan buat piutang Kasbon dijamin 100% atomik (sukses semua atau rollback total).
- **Pencarian Autocomplete `< 100ms` 100% Kompatibel Semua HP Android:** Virtual Table **FTS4 (`unicode61`)** tersedia bawaan di `/system/lib64/libsqlite.so` semua perangkat Android (API 26–36+) tanpa menambah ukuran APK, dilengkapi 4 trigger SQLite otomatis untuk indeks produk aktif & penghapusan arsip (`is_archived = 1`).
- **Anti-Overflow & Anti-Crash SQLite:**
  - Seluruh nominal uang Rupiah memakai **`long` (64-bit INTEGER)** — DILARANG `double`/`float`.
  - Seluruh query `IN (...)` otomatis dipecah per 500 item lewat `ChunkedQuery.fetchInChunks` agar tidak pernah menabrak batas `SQLITE_MAX_VARIABLE_NUMBER = 999`.
  - Nomor struk harian memakai urutan `LENGTH(invoice_no) DESC, invoice_no DESC LIMIT 1` agar aman melewati transaksi ke-`10000+`.
- **Standar Resmi Android Jetpack:** Mendukung `LiveData` untuk MVVM Java, zero native bloat, dan schema JSON terekspor otomatis di `pos-core/schemas/`.

Detail lengkap ada di [`docs/ERD_SCHEMA_JAVA.md`](docs/ERD_SCHEMA_JAVA.md) dan DDL SQLite murni ada di [`docs/schema_sqlite.sql`](docs/schema_sqlite.sql).

---

## 2. Struktur Folder Paket Ekspor

```text
nata-pos-java-export/
├── settings.gradle                     # Memuat :pos-core dan :app
├── build.gradle                        # AGP 9.3.1 (Java 17, compileSdk 36, minSdk 26)
├── gradlew / gradlew.bat               # Gradle Wrapper 9.5.0
├── pos-core/                           # <--- MODUL LIBRARY SIAP PINDAH KE PROYEK JAVA LAIN
│   ├── build.gradle                    # com.android.library (Room, LiveData, Gson, JUnit, Robolectric)
│   └── src/
│       ├── main/java/com/nata/pos/core/
│       │   ├── constants/PosConstants.java
│       │   ├── util/                   # CurrencyFormatter, UnitConverter, PinHasher, ChunkedQuery, UuidGenerator, TimeProvider
│       │   ├── domain/                 # CartManager, RbacGuard, BarcodeDebouncer, AppTab, UnauthorizedRoleException
│       │   ├── data/local/
│       │   │   ├── PosDatabase.java    # Room v3 + WAL + FTS4 + 4 Trigger + Partial Index
│       │   │   ├── entity/             # 11 Entity ERD lengkap (UUID v4, FK RESTRICT)
│       │   │   ├── model/              # ProductWithUnits
│       │   │   └── dao/                # 8 DAO lengkap (FTS4 RawQuery, Invoice anti-overflow)
│       │   ├── data/repository/        # AuthRepository, InventoryRepository, CheckoutRepository, TransactionRepository
│       │   └── service/                # ReceiptFormatter, KasbonReceiptFormatter, KulakanFormatter, ProfitLossReportService, LocalBackupService
│       └── test/java/com/nata/pos/core/
│           ├── DomainAndUtilsTest.java
│           └── PosDatabaseAndRepositoriesTest.java
├── app/                                # Modul Starter Android Studio (Demo UI Material 3 Biru Solid)
│   └── src/main/
│       ├── java/com/nata/pos/demo/MainActivity.java
│       └── res/                        # colors.xml, dimens.xml, themes.xml, activity_main.xml
├── .agents/skills/pos-java-rules/SKILL.md  # Skill AI Agent untuk proyek Java baru Anda
└── docs/
    ├── schema_sqlite.sql               # DDL SQLite murni (jika ingin inspeksi/migrasi)
    ├── ERD_SCHEMA_JAVA.md              # Dokumentasi arsitektur & pemetaan tipe data
    └── DESIGN_SYSTEM_ANDROID.md        # Panduan UI Biru Solid & Edge-to-Edge XML
```

---

## 3. Cara Membuka Langsung di Android Studio

1. Buka **Android Studio** -> pilih **File -> Open**.
2. Arahkan ke folder `nata-pos-java-export` ini lalu klik **OK**.
3. Pastikan **Gradle JDK** menggunakan Java 17+ (Settings -> Build, Execution, Deployment -> Build Tools -> Gradle).
4. Tunggu **Gradle Sync** selesai, lalu klik **Run (`:app`)** pada emulator/HP Android untuk melihat starter UI Biru Solid yang langsung menjalankan FTS4 + Checkout ACID + Laba Akrual.

---

## 4. Cara Ekspor / Menempelkan `:pos-core` ke Proyek Aplikasi Kasir Java Lain

### Opsi A — Import sebagai Submodul Gradle (Paling Direkomendasikan)
1. Salin seluruh folder `pos-core/` ke dalam root folder proyek Android Studio Java Anda.
2. Tambahkan di `settings.gradle` (atau `settings.gradle.kts`) proyek tujuan:
   ```groovy
   include(":pos-core")
   ```
3. Tambahkan dependensi di `app/build.gradle` proyek tujuan:
   ```groovy
   dependencies {
       implementation project(":pos-core")
   }
   ```
4. Pastikan `compileOptions` di `app/build.gradle` proyek tujuan memakai **Java 17** (`sourceCompatibility JavaVersion.VERSION_17`, `targetCompatibility JavaVersion.VERSION_17`) dan `minSdk >= 26`.
5. Opsional: Salin folder `.agents/skills/pos-java-rules/` ke root proyek Java Anda agar AI Agent di proyek baru otomatis patuh pada seluruh aturan bisnis POS ini.

### Opsi B — Salin Package Java Langsung ke Modul `:app` Proyek Tujuan
Jika proyek tujuan hanya memiliki 1 modul `:app`:
1. Salin isi `pos-core/src/main/java/com/nata/pos/core/` ke `app/src/main/java/com/nata/pos/core/` (lalu refactor package bila ingin memakai nama brand baru).
2. Tambahkan dependensi berikut di `app/build.gradle`:
   ```groovy
   implementation "androidx.room:room-runtime:2.7.1"
   annotationProcessor "androidx.room:room-compiler:2.7.1"
   implementation "androidx.lifecycle:lifecycle-livedata:2.8.7"
   implementation "com.google.code.gson:gson:2.11.0"
   ```
3. Salin token tema dari `app/src/main/res/values/{colors,dimens,themes}.xml` bila ingin memakai Design System Biru Solid.

---

## 5. Perintah Verifikasi (CLI / Terminal)

Jalankan dari dalam folder `nata-pos-java-export`:

```powershell
# Menjalankan seluruh unit test & tes integrasi Room SQLite + FTS4 + ACID
.\gradlew.bat :pos-core:testDebugUnitTest

# Memastikan APK debug starter (:app) terkompilasi bersih
.\gradlew.bat :app:assembleDebug
```
