# DESIGN.md — KASA Solid (Android POS · Java & Material 3 · Anti-AI-Slop)

## 1. Identity & Visual Direction
- **Produk**: Aplikasi kasir (Point of Sale) Android offline-first untuk toko kelontong dan UMKM, dibangun dengan Java dan XML Material 3.
- **Prinsip Utama**: Tenang, datar (*flat*), solid, dan nyaman dibaca berjam-jam oleh kasir. Seluruh permukaan memakai warna solid murni—**tanpa gradien, tanpa glow, tanpa blur kaca (*glassmorphism*), dan tanpa kombinasi banyak warna**.
- **Diferensiasi dari Acuan POS NATA**:
  - Tidak memakai *app bar* biru cerah, tidak memakai grid kartu 2 kolom yang sempit, dan tidak memakai banyak aksen warna dekoratif.
  - Menggunakan kanvas abu-abu netral lembut (`#F4F5F7`), kartu putih datar ber-border tipis `1dp` (`#DDE1E7`), dan **satu warna aksen solid** (*Deep Slate Teal* `#0F5C5C`).

## 2. Color System (Strict Single-Accent Solid Palette)
Seluruh warna di layout XML wajib merujuk ke token di `res/values/colors.xml`. Dilarang keras memakai `gradient`, `shadowColor` berwarna, atau *hardcoded hex*.

| Token (`colors.xml`) | Hex | Peran & Aturan Pemakaian |
| :--- | :--- | :--- |
| `pos_bg_canvas` | `#F4F5F7` | Latar utama seluruh layar (nyaman di mata, tidak menyilaukan) |
| `pos_surface` | `#FFFFFF` | Permukaan kartu, top bar datar, bottom bar, input, dan dialog |
| `pos_surface_muted` | `#EAEDF1` | Track progress bar, chip nonaktif, tombol sekunder, header tabel |
| `pos_border` | `#DDE1E7` | Garis tepi solid `1dp` pada kartu, input, dan pemisah bar |
| `pos_ink_primary` | `#111827` | Teks utama, judul, angka harga, tombol keypad (kontras > 14:1) |
| `pos_ink_secondary` | `#4B5563` | Subjudul, metadata stok/tanggal, label input (kontras > 7:1) |
| `pos_accent` | `#0F5C5C` | **Satu-satunya warna brand**: CTA utama, tab aktif, tombol konfirmasi |
| `pos_accent_soft` | `#E6F2F2` | Latar solid lembut untuk chip aktif dan tombol tonal `+ Tambah` |
| `pos_status_ok_text` | `#065F46` | Teks status Aman / Lunas / Kembalian positif |
| `pos_status_ok_bg` | `#ECFDF5` | Latar solid lembut status Aman / Lunas |
| `pos_status_warn_text` | `#92400E` | Teks status Piutang Belum Lunas / Peringatan Bluetooth |
| `pos_status_warn_bg` | `#FFFBEB` | Latar solid lembut peringatan piutang |
| `pos_status_err_text` | `#B42318` | Teks status Habis / Retur / Void / Hapus |
| `pos_status_err_bg` | `#FEF3F2` | Latar solid lembut status bahaya |

### Larangan Keras (Anti-Slop Color Gate)
- **Zero Gradient**: Tidak ada `linear-gradient` atau `radial-gradient` di kartu, header, tombol, maupun viewfinder.
- **Zero Glow & Heavy Shadow**: Kartu dipisahkan oleh garis `1dp` `#DDE1E7` (`cardElevation = 0dp`), bukan bayangan tebal atau *colored glow*.
- **Zero Rainbow Coding**: Jangan memberi warna berbeda-beda pada setiap kategori barang atau setiap ikon menu.

## 3. Typography & Readability
- **Font**:
  - **UI & Nominal**: `Inter` (atau `sans-serif` bawaan Android) dengan `fontFeatureSettings="tnum"` (*tabular figures*) pada semua angka Rupiah dan stok agar rata vertikal.
  - **Kode & Struk**: `monospace` khusus untuk nomor struk (`NATA-D1-...`), alamat MAC Bluetooth, dan *preview* struk 58mm/80mm.
- **Skala Ukuran (`sp`)**:
  - Nominal Utama (Total Bayar / Laba Bersih / Total Piutang): `22sp–24sp`, Bold (`700`), warna `#111827` atau `#0F5C5C`.
  - Judul Layar: `16sp`, Bold (`700`).
  - Nama Produk / Judul Kartu: `14sp`, SemiBold (`600`).
  - Teks Tubuh / Input / Tombol: `13sp–14sp`, Regular/Medium (`400–500`).
  - Metadata & Badge: `11sp–12sp`, Medium (`500`), *sentence case*.
- **Skala Teks Dinamis**: Pengaturan **Ukuran Teks (`Normal` / `Besar`)** di Profil harus berfungsi penuh tanpa memotong teks.

## 4. Layout & Ergonomi Mobile
- **Top Bar Datar**: Latar `#FFFFFF` dengan garis bawah `1dp` `#DDE1E7` dan `windowLightStatusBar = true`. Tidak ada blok header berwarna gelap/biru di atas setiap layar.
- **Bottom Navigation Solid**: Latar `#FFFFFF` dengan garis atas `1dp` `#DDE1E7`, indikator garis atas solid `2dp` warna `#0F5C5C` pada tab aktif. (Aturan RBAC: tab **Profil** disembunyikan untuk **Kasir**).
- **Spacing & Radius**:
  - Margin horizontal layar: `16dp`. Jarak antar kartu: `8dp–10dp`. Padding dalam kartu: `12dp–14dp`.
  - Radius konsisten dan tenang: `8dp` (tombol, input, chip), `12dp` (kartu), `16dp` (sudut atas `BottomSheetDialog`).
- **Target Sentuh & Anti-Overflow**:
  - Area sentuh tombol, stepper, dan keypad minimal `48dp × 48dp`.
  - Nama barang dan nominal panjang memakai `ellipsize="end"` atau *flex wrap* bersih agar tidak meluber di layar `360dp`.

## 5. Spesifikasi Komponen Utama (31 Layar)
- **Login PIN (`#01`–`#02`)**: Latar `#F4F5F7`, kartu ringkas identitas toko di atas, *segmented control* datar (`Master` | `Kasir`), 4 indikator titik PIN, dan keypad tombol kotak membulat (`8dp`) ber-border `#DDE1E7` di atas `#FFFFFF`.
- **Kasir Utama (`#03`)**: Top bar putih datar + chip `Ganti Shift`, bar pencarian + tombol scan barcode `#0F5C5C`, chip kategori horizontal datar, daftar produk baris tunggal (*list row*) dengan harga rata kanan (`tabular-nums`) dan stepper `− qty +`. Bar checkout solid `#0F5C5C` menempel rapi di atas bottom bar saat keranjang terisi.
- **Scan Barcode (`#04`)**: Viewfinder solid `#111827` (tanpa gradien/glow) dengan frame garis putih tipis `2dp` dan garis pemindai solid `#0F5C5C`, serta laci keranjang putih di bawah.
- **Checkout (`#05`–`#08`) & Struk (`#09`)**: *Bottom sheet* putih bersih, pemilih 4 metode bayar berbentuk segmen datar (`Tunai`, `Transfer`, `QRIS`, `Kasbon`), nominal cepat (`Uang Pas`, `Rp50.000`, `Rp100.000`), dan kartu struk putih dengan garis putus-putus (`dashed`) sederhana.
- **Stok, Import, Tambah Barang & Kulakan (`#10`–`#15`)**: Kartu stok datar dengan indikator angka stok jelas + *progress bar* solid `#0F5C5C` (berubah `#B42318` saat tipis/habis) dan 3 tombol teks datar (`Masuk`, `Retur`, `Edit`). Daftar Kulakan memakai footer solid `#FFFFFF` ber-border atas `1dp` dengan total estimasi modal rata kanan.
- **Riwayat, Kasbon & Laporan (`#16`–`#18`, `#26`)**: Kartu ringkasan solid `#FFFFFF` ber-border `#DDE1E7` dengan aksen angka `#0F5C5C` (Laba Bersih) dan `#92400E` (Piutang Belum Tertagih). Grafik batang mingguan memakai track `#EAEDF1` dan bar solid `#0F5C5C`.
- **Profil & Pengaturan (`#19`–`#31`)**: Daftar menu bersih dalam kartu putih ber-border dengan pemisah `1dp`, tanpa ikon lingkaran warna-warni.

## 6. Dials & Guardrails
- **Dials**: `ENERGY 1` · `RHYTHM 2` · `MOTION 1` (tenang, cepat, tanpa animasi dekoratif).
- **Integritas Fungsi**: Seluruh logika bisnis Java, skema SQLite v3, RBAC Master vs Kasir, auto-hide stok 0 di katalog cepat, jeda 2 detik scanner, cetak Bluetooth ESC/POS 58mm/80mm, ekspor PDF/Excel 3 sheet, impor Excel/CSV, backup JSON, dan log audit **wajib dipertahankan 100%**.