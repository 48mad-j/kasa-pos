# KASA POS (Android Native Java)

Aplikasi kasir (Point of Sale) offline-first untuk warung dan toko ritel berbasis **Android Native Java 17**, **AndroidX Room (`2.7.1`)**, **SQLite WAL + FTS4**, dan **Material 3** (mendukung tema Terang, Gelap, dan mengikuti sistem). Proyek ini terdiri dari dua modul Gradle: `:pos-core` (pustaka logika bisnis & database lokal) dan `:app` (aplikasi Android lengkap).

---

## 1. Fitur Utama

### Keamanan Mode 1 Pemilik (PIN 4 Digit & Sidik Jari)
- **Setup Awal 2 Langkah:** Atur identitas toko, PIN keamanan 4 digit, opsi kunci layar & sidik jari, serta pertanyaan pemulihan offline.
- **Kunci Layar Opsional:** Aktif secara default saat aplikasi dibuka, dan dapat dimatikan atau dinyalakan kapan saja di menu **Profil > Keamanan**. Jika dimatikan, aplikasi langsung masuk ke Meja Kasir tanpa layar kunci.
- **PIN 4 Digit + Sidik Jari:** PIN di-hash lokal menggunakan Salted SHA-256 (`PinHasher`) dengan proteksi lockout 30 detik setelah 5 kali percobaan salah. Buka kunci menggunakan sidik jari memakai `androidx.biometric:biometric:1.1.0` (`BiometricPrompt`) dengan tombol fallback **Gunakan PIN**, ditambah pemulihan PIN offline menggunakan pertanyaan keamanan.

### Meja Kasir Cepat & Multi-Satuan
- Beralih cepat antara mode **Penjualan Tunai** dan **Catat Kasbon**.
- Pencarian produk instan berbasis **SQLite FTS4** (`unicode61`) serta rel akses cepat **Sering dibeli**.
- Pilihan satuan ganda (eceran/grosir seperti Pcs & Dus) langsung di baris katalog tanpa dialog berantai.
- Scanner barcode dengan jeda proteksi anti-dobel-scan **2 detik** (`BarcodeDebouncer`, FR-05).
- Checkout Bottom Sheet dengan metode **Tunai** (chip uang cepat), **Transfer**, **QRIS Statis Offline**, dan **Kasbon**, diskon per item maupun per nota, serta cetak struk **ESC/POS 58mm/80mm** dan kirim struk ke **WhatsApp**.

### Buku Stok, Kulakan, & Impor CSV
- Filter cepat stok (**Habis**, **Stok Tipis**, **Expired**, **Aktif**, dan **Arsip**) lengkap dengan badge jumlah stok kritis pada navigasi tab **Barang**.
- Pengarsipan produk non-destruktif (`is_archived = 1`) yang membebaskan barcode produk lama melalui partial unique index.
- Daftar **Kulakan** otomatis untuk barang menipis lengkap dengan estimasi modal, kirim pesan ke supplier via WhatsApp, catat restock massal, dan impor produk via CSV.
- Seluruh perubahan stok dan harga tercatat pada log audit (`stock_price_logs`, BR-02).

### Riwayat Transaksi & Buku Kasbon
- Pembatalan transaksi (**Void**) secara atomik tanpa hard-delete: status nota berubah menjadi `VOID`, stok dikembalikan otomatis (`VOID_RESTORE`), dan piutang kasbon terkait ikut di-void.
- Pencatatan cicilan dan pelunasan kasbon dengan tombol nominal cepat serta bukti cetak ESC/POS dan kirim WhatsApp.

### Hub Profil, Laba/Rugi Akrual, & Backup Lokal
- Ringkasan **Omzet**, **Laba Bersih Akrual** (dihitung dari HPP Snapshot pada saat checkout), dan **Piutang Kasbon** terpisah, dilengkapi grafik laba mingguan serta ekspor **PDF** dan **CSV/Excel 3-Sheet**.
- Pengaturan identitas toko (termasuk unggah logo & gambar QRIS statis lokal), keamanan (kunci layar, sidik jari, ubah PIN), template struk 58mm/80mm dengan pratinjau langsung, perangkat printer Bluetooth, backup/restore lokal JSON skema DB v3 dalam 1 transaksi ACID, reset data toko, log diagnostik, tema Terang/Gelap/Sistem, skala teks (`1.0x`/`1.12x`), dan panduan 10 langkah.

### Tata Letak Adaptif 3 Breakpoint
- **Ponsel (`< 600dp`):** Navigasi bawah (`BottomNavigationView`), bottom sheet checkout, dan sub-halaman penuh di Profil.
- **Tablet (`>= 600dp`, `layout-sw600dp`):** Split-pane pada Layar Kunci, Meja Kasir (katalog + keranjang live), Riwayat/Kasbon (Master-Detail 50/50), dan Profil (Master-Detail 44/56).
- **Layar Lebar (`>= 840dp`, `layout-w840dp`):** Rail navigasi samping (`NavigationRailView`) dengan ruang kerja penuh.

---

## 2. Arsitektur Database Lokal (`:pos-core`)

Modul `:pos-core` memakai **AndroidX Room (`2.7.1`)** di atas SQLite mode **WAL (`WRITE_AHEAD_LOGGING`)** dengan **Virtual Table FTS4** (`products_fts`, tokenizer `unicode61`), 4 trigger sinkronisasi FTS4 otomatis, dan partial unique index barcode aktif:

- **100% Offline-First & ACID:** Seluruh checkout, void, pelunasan kasbon, dan restore backup dijalankan di dalam `db.runInTransaction(...)`.
- **Tipe Data Aman:** Nominal Rupiah selalu `long` (64-bit INTEGER), stok selalu `int` dalam satuan dasar (`baseUnit`), dan primary key memakai UUID v4 (`UuidGenerator`).
- **Anti-Crash & Anti-Overflow:** Query `IN (...)` otomatis dipecah per 500 ID melalui `ChunkedQuery.fetchInChunks`, dan penomoran struk harian memakai urutan `LENGTH(invoice_no) DESC, invoice_no DESC LIMIT 1` agar aman melewati transaksi ke-`10000+`.
- **Skema Terekspor:** Definisi skema Room v3 tersimpan di [`pos-core/schemas/`](pos-core/schemas/com.nata.pos.core.data.local.PosDatabase/3.json), dengan dokumentasi ERD di [`docs/ERD_SCHEMA_JAVA.md`](docs/ERD_SCHEMA_JAVA.md) dan DDL SQLite di [`docs/schema_sqlite.sql`](docs/schema_sqlite.sql).

---

## 3. Struktur Proyek

```text
kasa-pos/
├── settings.gradle                     # Memuat modul :pos-core dan :app
├── build.gradle                        # Android Gradle Plugin 9.3.1
├── gradlew / gradlew.bat               # Gradle Wrapper 9.5.0
├── pos-core/                           # Modul Android Library (logika bisnis & Room SQLite)
│   ├── build.gradle                    # Room 2.7.1, LiveData 2.8.7, Gson 2.11.0, Robolectric 4.14.1
│   ├── schemas/                        # Ekspor skema Room DB v3
│   └── src/
│       ├── main/java/com/nata/pos/core/
│       │   ├── constants/              # PosConstants (termasuk APP_LOCK_ENABLED & BIOMETRIC_ENABLED)
│       │   ├── util/                   # CurrencyFormatter, UnitConverter, PinHasher, ChunkedQuery, CsvParser, UuidGenerator, TimeProvider
│       │   ├── domain/                 # CartManager, BarcodeDebouncer, AppTab, RbacGuard
│       │   ├── data/local/             # PosDatabase (WAL + FTS4 + 4 Trigger), 11 Entity, 8 DAO
│       │   ├── data/repository/        # AuthRepository, InventoryRepository, CheckoutRepository, TransactionRepository
│       │   └── service/                # ReceiptFormatter, KasbonReceiptFormatter, KulakanFormatter, ProfitLossReportService, LocalBackupService
│       └── test/java/com/nata/pos/core/
│           ├── DomainAndUtilsTest.java
│           ├── PosDatabaseAndRepositoriesTest.java
│           └── StressAndRegressionTest.java
├── app/                                # Modul Aplikasi Android (:app)
│   ├── build.gradle                    # Material 3 1.12.0, AppCompat 1.7.0, Biometric 1.1.0
│   └── src/main/
│       ├── AndroidManifest.xml         # Izin USE_BIOMETRIC & FileProvider
│       ├── java/com/nata/pos/demo/
│       │   ├── MainActivity.java       # Host navigasi 3 breakpoint, tema DayNight, skala teks, tur 10 langkah
│       │   ├── PosAppViewModel.java    # Shared ViewModel, auto-masuk saat kunci nonaktif, state keranjang
│       │   └── ui/
│       │       ├── setup/              # SetupFragment (wizard 2 langkah)
│       │       ├── auth/               # PinLoginFragment & BiometricAuthHelper
│       │       ├── kasir/              # KasirFragment, KasirProductAdapter, CartItemAdapter
│       │       ├── barang/             # BarangFragment, InventoryProductAdapter, KulakanAdapter
│       │       ├── transaksi/          # TransaksiFragment, TransactionAdapter, KasbonAdapter
│       │       ├── profil/             # ProfilFragment (Laba/Rugi, Identitas Toko, Keamanan, Struk, BT, Backup, Diagnostik)
│       │       └── common/             # WeeklyBarChartView, ZigZagEdgeView, ReportPdfExporter, StoreMediaHelper, KasaDiagnosticsLog
│       └── res/                        # Layout ponsel, layout-sw600dp, layout-w840dp, values, values-night, drawable
└── docs/
    ├── privacy-policy.html             # Halaman Kebijakan Privasi publik (ID/EN) untuk Google Play Console
    ├── ERD_SCHEMA_JAVA.md              # Dokumentasi ERD & pemetaan tipe data Java
    ├── schema_sqlite.sql               # DDL SQLite murni
    ├── DESIGN_SYSTEM_ANDROID.md        # Panduan awal Material 3 Android
    ├── REDESIGN_BUKU_KAS.md            # Dokumen eksplorasi desain
    └── preview/                        # Pratinjau HTML/CSS/JS statis
└── play-console-assets/
    ├── app-icon-512x512.png            # Ikon Aplikasi Play Console (512x512, PNG 32-bit alpha)
    └── feature-graphic-1024x500.png    # Grafis Unggulan Play Console (1024x500, PNG 24-bit tanpa alpha)
```

---

## 4. Aset & Kebijakan Privasi Google Play Console

- **Kebijakan Privasi (Web):** [`docs/privacy-policy.html`](docs/privacy-policy.html) (dapat langsung dipublikasikan via GitHub Pages ke `https://48mad-j.github.io/kasa-pos/privacy-policy.html`) dan tersedia langsung di dalam aplikasi melalui **Profil > Kebijakan Privasi**.
- **Ikon Aplikasi:** [`play-console-assets/app-icon-512x512.png`](play-console-assets/app-icon-512x512.png) (`512 × 512 px`, PNG 32-bit dengan alpha, `< 1024 KB`).
- **Grafis Unggulan (Feature Graphic):** [`play-console-assets/feature-graphic-1024x500.png`](play-console-assets/feature-graphic-1024x500.png) (`1024 × 500 px`, PNG 24-bit tanpa alpha, `< 15 MB`).

---

## 5. Kebutuhan & Cara Menjalankan di Android Studio

- **Android Studio** dengan **JDK 17+** (Gradle Wrapper `9.5.0`, AGP `9.3.1`).
- **Android SDK:** `compileSdk 36`, `targetSdk 36`, `minSdk 26` (Android 8.0+).

Langkah menjalankan:
1. Clone repositori ini lalu buka di Android Studio melalui **File > Open**.
2. Pastikan **Gradle JDK** menggunakan Java 17 atau lebih baru (**Settings > Build, Execution, Deployment > Build Tools > Gradle**).
3. Tunggu proses **Gradle Sync** selesai, lalu jalankan konfigurasi **Run (`:app`)** pada perangkat Android atau emulator.
4. Untuk menguji fitur **Sidik Jari** di emulator Android, daftarkan sidik jari terlebih dahulu lewat **Settings > Security > Fingerprint** di emulator, lalu kirim sentuhan sensor dari panel **Extended Controls > Fingerprint**.

---

## 6. Menggunakan `:pos-core` di Proyek Android Java Lain

1. Salin folder `pos-core/` ke root proyek Android Studio tujuan.
2. Tambahkan `include(":pos-core")` pada `settings.gradle` (atau `settings.gradle.kts`).
3. Tambahkan `implementation project(":pos-core")` di `app/build.gradle` proyek tujuan dengan `sourceCompatibility JavaVersion.VERSION_17`, `targetCompatibility JavaVersion.VERSION_17`, dan `minSdk >= 26`.

---

## 7. Perintah Verifikasi (CLI)

Jalankan dari root folder proyek:

```powershell
# Menjalankan seluruh 36 unit test & tes integrasi Room SQLite + FTS4 + ACID (JUnit 4 + Robolectric)
.\gradlew.bat :pos-core:testDebugUnitTest --no-daemon

# Membangun APK debug (:app)
.\gradlew.bat :app:assembleDebug --no-daemon
```
