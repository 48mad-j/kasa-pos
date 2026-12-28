# Redesign Total UX & UI: KASA POS Buku Kas Tinta & Kertas

Dokumen ini merinci perombakan total **pengalaman pengguna (UX)** dan tampilan **Buku Kas Tinta & Kertas (Editorial Ledger)** untuk seluruh 6 modul aplikasi kasir Android offline-first KASA POS. Seluruh modul, skema SQLite v3, transaksi ACID, HPP Snapshot, RBAC 2 Role (`MASTER` dan `KASIR`), jeda scanner 2 detik (`FR-05`), log audit (`BR-02`), cetak ESC/POS, impor CSV, dan backup JSON dipertahankan 100% tanpa mengubah kode aplikasi Android.

Preview interaktif UX baru: [docs/preview/index.html](preview/index.html).

---

## 1. Masalah UX Lama vs Arsitektur UX Baru

Desain sebelumnya masih memperlakukan aplikasi kasir seperti kumpulan form dan daftar kartu CRUD biasa (terlalu banyak modal bertumpuk, 3 sampai 4 tombol diulang pada setiap kartu stok, checkout 1 lembar panjang yang harus digulir, dan navigasi pengaturan yang terpisah dalam banyak popup). Redesign UX total ini memindahkan beban kerja dari pengguna ke sistem berdasarkan ritme nyata toko kelontong:

| Modul | Pola UX Lama (Masalah) | Arsitektur UX Baru (Buku Kas Tinta & Kertas) |
| :--- | :--- | :--- |
| **0. Setup Awal** | 9 field menumpuk dalam 1 halaman gulir panjang; tombol Restore tersembunyi di paling bawah. | **Onboarding Terarah 3 Langkah** (`1. Toko & Master` → `2. Pemulihan Offline` → `3. Kasir Opsional`) dengan pratinjau kartu identitas toko real-time dan tombol cepat `Pulihkan Backup JSON` tepat di atas. |
| **1. Login PIN** | Semua elemen vertikal seragam; informasi batas salah PIN baru muncul setelah salah; pemulihan PIN membuka dialog terpisah. | **Kartu Shift & Indikator Percobaan**: pilihan kartu akun menampilkan ringkasan hak akses (`4 tab penuh` vs `3 tab baca-saja`), 5 titik sisa percobaan terlihat jelas sebelum lockout 30 detik, dan form `Lupa PIN` berganti langsung secara inline di panel keypad. |
| **2. Kasir, Scanner & Checkout** | Cari & scan di sudut atas jauh dari jempol; produk multi-satuan selalu memunculkan popup; checkout harus menggulir panjang; shortcut tunai statis (`Rp50rb`/`Rp100rb` meski total `Rp120rb`). | **Meja Nota Cepat**: (1) Strip **Sering dibeli** 1-ketuk dari histori transaksi nyata; (2) Pilihan satuan (`Pcs`/`Dus`) langsung inline di baris produk tanpa popup; (3) Di ponsel, bilah **Cari + Scan + Slip Belanja** berada di zona jempol bawah; (4) Di tablet/lebar, panel kanan adalah **Kertas Nota Live** yang langsung tertulis baris demi baris saat kasir mengetuk barang; (5) Checkout 2 tahap (**Tinjau item** ↔ **Bayar**) dengan **saran nominal tunai dinamis** yang dihitung dari total nota (contoh total `Rp68.000` menawarkan `Pas Rp68.000`, `Rp70.000`, `Rp100.000`) dan editor diskon inline tanpa browser prompt. |
| **3. Stok & Harga** | Setiap kartu mengulang 3 tombol berat (`Masuk`, `Retur`, `Edit`) + `Arsip` sehingga layar cepat penuh dan bising. | **Triase Pengecualian (Exception-First)**: Baris ringkasan interaktif di atas (`Habis`, `Menipis`, `Expired`, `Aktif`) bertindak sebagai filter 1-ketuk; daftar barang tampil ringkas dalam baris buku gudang dengan 1 aksi cepat (`+ Stok`) dan laci detail *expandable* (`Masuk`, `Retur`, `Edit`, `Arsip`) saat diketuk. Sheet Stok Masuk/Retur menyediakan tombol preset jumlah (`+5`, `+10`, `+1 Dus`). |
| **4. Riwayat & Buku Kasbon** | Daftar riwayat polos; detail nota selalu menutup layar penuh; nominal cicilan selalu diketik manual. | **Buku Harian & Master-Detail**: Strip ringkasan shift harian (`Omzet`, `Transaksi`, `Void`) di atas daftar; pada tablet/lebar detail nota atau kartu kasbon terbuka **langsung di panel kanan** (master-detail); di ponsel memakai sub-lembar dengan panel konfirmasi `Void` inline khusus Master (atau cap baca-saja untuk Kasir); cicilan kasbon dilengkapi tombol nominal cepat (`Rp20.000`, `Rp50.000`, `Lunasi sisa`). |
| **5. Profil Hub (Master)** | 9 menu identik membuka 9 popup terpisah; angka Laba Bersih tersembunyi di balik klik menu pertama. | **Meja Pemilik (Owner Control Desk)**: Kartu ringkasan **Laba Bersih Akrual & Piutang** langsung hadir di beranda Profil; di tablet/lebar layar terbagi menjadi **Master-Detail 2 panel** (menu di kiri, panel pengaturan aktif tampil penuh di kanan tanpa modal); di ponsel setiap pengaturan terbuka sebagai sub-halaman bersih bertombol `← Profil` agar form kompleks seperti Laporan Laba/Rugi dan Template Struk 58mm/80mm terasa lega. |

---

## 2. Identitas Visual & Sistem Warna (WCAG AA/AAA)

Seluruh warna mempertahankan palet **Buku Kas Tinta & Kertas** dengan rasio kontras terverifikasi via `contrast-check.py` (minimal `5.30:1`, rata-rata `> 7:1` WCAG AAA). Dial desain: `ENERGY 2 / RHYTHM 2 / MOTION 1`.

| Peran Token | Hex | Pasangan Teks / Latar | Rasio Kontras |
| :--- | :--- | :--- | :--- |
| Kanvas kertas (`--paper-canvas`) | `#FAF8F4` | Teks `#18181B` di atas `#FAF8F4` | `16.70:1` (AAA) |
| Permukaan slip (`--paper-card`) | `#FFFFFF` | Teks `#18181B` di atas `#FFFFFF` | `17.72:1` (AAA) |
| Jalur baris (`--paper-ruled`) | `#F3EFE6` | Teks `#57534E` di atas `#F3EFE6` | `6.65:1` (AA) |
| Tinta utama (`--ink-primary`) | `#18181B` | Judul, nama barang, teks tombol Amber | `16.70:1` (AAA) |
| Tinta sekunder (`--ink-muted`) | `#57534E` | Metadata stok, tanggal, subjudul | `7.19:1` (AAA) |
| Indigo stempel (`--indigo-stamp`) | `#1F356B` | Harga, aksi konfirmasi, grafik | `11.12:1` (AAA) |
| Indigo pekat (`--indigo-dark`) | `#14224A` | Hero Login, Slip Belanja, Laba Bersih | `15.47:1` (AAA) |
| Sorotan angka di gelap (`--indigo-highlight`) | `#A8C5FF` | Label & metadata di atas `#14224A` | `8.91:1` (AAA) |
| Aksen CTA utama Amber (`--amber-cta`) | `#F2A81D` | Teks `#18181B` di atas `#F2A81D` | `8.77:1` (AAA) |
| Amber di gelap (`--amber-on-dark`) | `#F6C453` | Total nominal di atas `#14224A` | `9.53:1` (AAA) |
| Tinta peringatan (`--amber-ink`) | `#92400E` | Teks `#92400E` di atas `#FEF3C7` | `6.37:1` (AA) |
| Stempel sukses/lunas (`--green-stamp`) | `#146342` | Teks `#146342` di atas `#E6F4EC` | `6.40:1` (AA) |
| Stempel bahaya/void (`--red-stamp`) | `#B91C1C` | Teks `#B91C1C` di atas `#FEE2E2` | `5.30:1` (AA) |

---

## 3. Ergonomi Mobile, Multi-Breakpoint & Aturan Bisnis Utuh

1. **Tiga Rentang Tata Letak Nyata**:
   - **Ponsel (`< 600dp`, uji `360px` & `390px`)**: Satu kolom, zona aksi kasir di bagian bawah (ibu jari), navigasi bawah `56px` bergaris tinta atas, sub-halaman penuh bertombol kembali untuk pengaturan Master.
   - **Tablet (`600dp–839dp`, uji `768px`)**: Split-pane langsung di Login (44/56), Kasir (58% katalog / 42% kertas nota live), Riwayat & Kasbon (daftar kiri / detail kanan), dan Profil (menu kiri / panel aktif kanan).
   - **Layar Lebar (`>= 840dp`, uji `1140px+`)**: Navigasi berpindah ke **rail samping tetap** di kiri dengan ruang kerja penuh di kanan, dan daftar stok meluas otomatis sesuai lebar.
2. **Standar Sentuh & Skala Teks**:
   - Semua tombol, chip, stepper, dan tab minimal `44px × 44px` (`48px` aksi utama, `64px` keypad PIN).
   - Mendukung skala teks **Normal (`1.0x`)** dan **Besar (`1.12x`)** tanpa memotong label atau menyebabkan scroll horizontal.
3. **Nol Perubahan Aturan Bisnis**:
   - Offline-First 100%, nominal integer `long`, stok satuan dasar `int`, Checkout & Void ACID tanpa hard-delete, HPP Snapshot Laba Akrual terpisah dari piutang, PIN 4 digit + lockout 30 dtk setelah 5x salah, RBAC `MASTER` vs `KASIR`, auto-hide stok 0 di katalog cepat (muncul saat dicari dengan cap `Habis`), jeda scanner 2 dtk (`FR-05`), Audit Log `BR-02`, ESC/POS 58mm/80mm & Nota WA, impor CSV, serta backup/restore JSON DB v3.
