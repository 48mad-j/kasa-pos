# Design System Android Java — Biru Solid NATA POS

Panduan token visual dan tata letak XML Material 3 agar aplikasi kasir Java tetap bersih, terang, cepat dipindai kasir, dan nyaman dipakai satu tangan di HP maupun layar lebar di Tablet.

## 1. Token Warna (`res/values/colors.xml`)

| Peran | Resource XML | Hex | Penggunaan |
|---|---|---|---|
| Primer Solid | `@color/nata_primary` | `#1D63ED` | AppBar, tombol utama Checkout/Bayar, tab aktif |
| Primer Tekan | `@color/nata_primary_pressed` | `#154BB8` | State pressed/focus tombol utama |
| Biru Lembut | `@color/nata_primary_soft` | `#EFF6FF` | Highlight chip aktif, baris ringkasan Laba Bersih |
| Border Biru | `@color/nata_primary_border` | `#BFDBFE` | Garis tepi panel highlight |
| Latar Utama | `@color/nata_background` | `#F8FAFC` | Latar belakang layar utama |
| Permukaan Kartu | `@color/nata_surface` | `#FFFFFF` | Kartu produk, keranjang, dialog, bottom sheet |
| Border Netral | `@color/nata_border` | `#E2E8F0` | Garis tepi `1dp` kartu (`cardElevation="0dp"`) |
| Teks Utama | `@color/nata_text_primary` | `#0F172A` | Nama produk, nominal total, judul layar |
| Teks Sekunder | `@color/nata_text_secondary` | `#475569` | Label metadata, kategori, kasir |
| Sukses | `@color/nata_success` / `#DCFCE7` | `#15803D` | Lunas, stok aman, transaksi selesai |
| Peringatan | `@color/nata_warning` / `#FEF3C7` | `#B45309` | Stok menipis, kasbon belum lunas |
| Bahaya | `@color/nata_danger` / `#FEE2E2` | `#B91C1C` | VOID, stok habis, error validasi |

## 2. Aturan Desain Wajib

1. **ZERO Gradasi:** Jangan menggunakan `gradient` drawable pada header, kartu, ataupun tombol.
2. **Flat Bordered Card:** Gunakan `MaterialCardView` dengan `app:cardElevation="0dp"`, `app:strokeWidth="1dp"`, `app:strokeColor="@color/nata_border"`, dan `app:cardCornerRadius="14dp"`.
3. **Target Sentuh Kasir:** Semua tombol aksi, stepper `+/-`, dan tombol keypad PIN wajib minimal **`48dp`** (`52dp` untuk tombol utama).
4. **Edge-to-Edge SafeArea (Android 15+):** Wajib memanggil `EdgeToEdge.enable(this)` dan memasang `ViewCompat.setOnApplyWindowInsetsListener(...)` pada container atas & bawah (lihat contoh di `app/src/main/java/com/nata/pos/demo/MainActivity.java`).
5. **Responsif HP & Tablet (`sw600dp`):**
   - Ponsel (`< 600dp`): 1 kolom daftar produk + sticky bottom cart bar + BottomSheet keranjang.
   - Tablet (`>= 600dp`): Buat `res/layout-sw600dp/` dengan Split-Pane (kiri `60%` katalog/scanner, kanan `40%` panel keranjang & pembayaran).
