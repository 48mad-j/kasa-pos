# KASA POS — panduan implementasi Android

Baca [prompt Antigravity](PROMPT-ANTIGRAVITY.md) dan buka PNG asli sebelum mulai. Paket ini berisi rancangan. Kode aplikasi belum diubah untuk menerapkan rebranding ini. Gunakan sumber Java dan XML di salinan kerja saat ini sebagai acuan perilaku. Ada perubahan lokal dan berkas baru yang belum masuk Git, termasuk pemindai, printer, impor dan pengujian. Periksa `git status --short` dan `git diff` sebelum bekerja. Pertahankan perubahan tersebut.

## Keputusan desain

- KASA melayani kafe, retail, minimarket, grosir dan kelontong. Pakai satu katalog, satu keranjang dan satu alur transaksi untuk semua jenis usaha.
- Foto dan satuan jual adalah dua atribut produk yang independen. Dalam tampilan grid, tampilkan foto bersama semua pilihan satuan yang muat. Rujukan utama untuk kombinasi ini adalah 09 dan 10. Daftar dan Pemindai tetap tersedia. Hindari pemisahan jenis toko atau pemisahan katalog berdasarkan foto.
- Pemilik boleh menambahkan, mengganti atau menghapus foto di Tambah Barang dan Edit Barang. Barang tanpa foto tetap bisa disimpan, dicari, dipindai, dijual dan diedit.
- Arah warna mengikuti Tabetei. Gunakan mode terang di tablet, termasuk saat sistem gelap. Mockup HP juga terang. Pertahankan dukungan aksesibilitas dan kontras tema HP bila tema malam tersedia.
- Arahan rebranding pengguna menggantikan ketentuan biru solid di `docs/DESIGN_SYSTEM_ANDROID.md` dan bagian visual `.agents/skills/pos-java-rules/SKILL.md`. Aturan bisnis, keamanan, integritas data dan platform tetap berlaku. Baca `AGENTS.md` dan skill lokal sesuai lingkup kerja.
- Teks, nama toko, produk, merek kemasan, stok, harga dan akun pada PNG hanya contoh. Gunakan data aktif dan ikon Android yang sesuai. Jangan menyalin status bar iOS, membuat bilah sistem palsu atau memakai PNG sebagai layar aplikasi.

## Peta visual

| PNG | Hal yang perlu diikuti |
|---|---|
| [01 · Daftar HP](KASA-Mockup/01-Kasir-Daftar.png) | Nama, stok, harga, tambah atau koreksi jumlah, total tetap terlihat. |
| [02 · Grid HP](KASA-Mockup/02-Kasir-Grid.png) | Dua kolom foto untuk barang satu satuan, harga dan pengatur jumlah ringkas. |
| [03 · Grid tablet](KASA-Mockup/03-Kasir-Tablet.png) | Navigasi samping, katalog, keranjang terbuka dan tombol Bayar. |
| [04 · Tambah barang](KASA-Mockup/04-Tambah-Barang.png) | Foto opsional di atas formulir. Terapkan juga saat edit. Pertahankan input satuan tambahan dan simpan beruntun. |
| [05 · Kelontong HP](KASA-Retail/05-HP-Kelontong.png) | Daftar tanpa foto dengan tombol eceran dan dus pada baris produk. |
| [06 · Retail HP](KASA-Retail/06-HP-Retail.png) | Foto dan produk tanpa foto berdampingan. Gunakan ukuran kemasan jika tersedia, satuan dan stok bila ukuran tidak tersedia. |
| [07 · Grosir tablet](KASA-Retail/07-Tablet-Grosir.png) | Perbandingan satuan, konversi dan subtotal per baris di keranjang. |
| [08 · Pemindai tablet](KASA-Retail/08-Tablet-Minimarket.png) | Pindai atau cari, baris terakhir disorot, harga, jumlah, subtotal, koreksi dan pembayaran. |
| [09 · Grid multi-satuan HP](KASA-Grid-Multisatuan/09-HP-Grid-Multisatuan.png) | Dua kolom. Foto di atas nama, stok dasar dan sepasang tombol satuan. |
| [10 · Grid multi-satuan tablet](KASA-Grid-Multisatuan/10-Tablet-Grid-Multisatuan.png) | Tiga kolom bila muat, pilihan unit langsung di bawah tiap foto, keranjang di kanan. |

[Perbandingan sebelum dan sesudah](KASA-Desain.md) mencakup 01–10. [PDF tim](KASA-Desain.pdf) mencakup 01–08. Gambar sebelum berasal dari simulasi `docs/preview`, bukan tangkapan APK. Setiap folder PNG berisi prompt ImageGen untuk penelusuran desain. Gunakan panduan ini untuk menyelesaikan perbedaan antarcontoh.

## Warna dan komponen

Palet berikut menjadi acuan implementasi. Nilai netral dan ukuran merupakan titik awal yang perlu diperiksa di perangkat.

| Peran | Nilai | Pemakaian |
|---|---|---|
| Aksen | `#E63A00` | Logo KASA miring tebal, ikon aktif, garis kategori, tanda tambah |
| Aksi utama | `#C83200` | Tombol Bayar atau Simpan dengan teks putih, teks aktif kecil bila kontras cukup |
| Dasar dan panel | `#FAF8F5`, `#FFFFFF` | Latar hangat dan bidang kerja terang |
| Teks | `#242321`, `#69645E` | Nama dan nominal, kemudian stok dan keterangan |
| Pilihan dan garis | `#FFE6D5`, `#E4DFDA` | Satuan terpilih disertai angka, pemisah tipis |

Gunakan token terpusat, audit selector, drawable, tema malam, dialog, ikon, warna yang dipasang dari Java dan semua tab. Hindari biru sebagai warna UI, gradien, bayangan tebal, kartu bertumpuk dan kategori pelangi. Pertahankan warna status seperlunya dengan ikon atau label. Warna asli kemasan boleh muncul. Gunakan sans serupa Plus Jakarta Sans atau font sistem lokal, angka rupiah dengan pemisah titik, teks 14–16 sp, judul 20–24 sp, jarak kelipatan 4/8 dp, tepi 12–16 dp, radius 8–12 dp. Target sentuh minimal 48 dp. Periksa kontras teks biasa 4,5:1, ikon bermakna dan teks besar 3:1.

## Perilaku dan usulan bawaan

Pilihan awal, letak pengalih dan penanganan lebih dari dua unit berikut adalah usulan teknis yang bisa dievaluasi tim.

1. Mulai dari Daftar bila belum ada preferensi. Pengalih di kanan kategori membuka Daftar, Grid dan Pemindai. Simpan pilihan per toko di perangkat. Pertahankan keranjang, diskon, metode bayar, pencarian dan kategori saat berpindah atau berotasi. Pemindai mengutamakan tabel transaksi. Di HP gunakan baris ringkas dan total melekat di bawah. Kamera hanya aktif atas tindakan pengguna.
2. Header menampilkan KASA, toko aktif dan kunci. Tampilkan akun bila muat. Di bawahnya ada Cari barang, tombol barcode dan kategori horizontal dengan Semua aktif. HP memakai navigasi bawah Kasir, Barang, Riwayat, Profil. Tablet lebar memakai navigasi samping. Pertahankan akses ganti shift, Kasbon, Sering dibeli dan fungsi lama yang tidak terlihat pada gambar.
3. Satu satuan memakai harga dan tombol tambah, lalu kontrol kurang/jumlah/tambah. Dua satuan memakai dua tombol berisi nama satuan dan harga per satuan. Untuk lebih dari dua, tampilkan dua pilihan utama dan akses Satuan lain. Ketukan menambah satu unit yang tepat. Tunjukkan jumlah per pasangan produk dan satuan. Koreksi di keranjang. Tulis “2 × Rp18.000” dan subtotal “Rp36.000” agar harga satuan jelas.
4. Stok tetap dalam satuan dasar. Perhitungkan semua baris satu produk saat menentukan sisa. Hindari penjualan melebihi stok. Pisahkan jumlah jenis produk dari jumlah item yang dibeli. Tampilkan isi dus berdasarkan data konversi. Produk habis tetap terbaca dengan aksi tambah nonaktif.
5. Grid mencampur produk dengan atau tanpa foto, satu atau banyak satuan. Samakan tinggi area foto per baris, pertahankan rasio dan kemasan utuh. Hindari ikon gambar rusak. Jangan mengarang berat. Kurangi kolom atau susun tombol vertikal saat harga panjang, layar sempit atau font besar. Pastikan baris terakhir dapat digulir melewati tombol Bayar dan papan ketik.
6. Pencarian instan tetap lokal. Tangani hasil kosong dan kueri yang datang terlambat. Pemindaian saat ini menambah satu satuan dasar. Pertahankan aturan itu, jeda barcode identik 2 detik dan jalur pencarian manual ketika izin ditolak. Tampilkan umpan balik barcode tidak dikenal. Pertahankan tahap tinjau, diskon, uang kembali, QRIS, transfer dan Kasbon sesuai kemampuan yang sudah ada.

## Titik masuk implementasi

Proyek Android Java 17, XML, Gradle Wrapper, minSdk 26, compile/target 36. Pertahankan arsitektur ini. Kerjakan bertahap dan periksa diff setiap tahap.

| Tahap | Lokasi relatif ke proyek |
|---|---|
| 1. Tema dan navigasi | `app/src/main/res/values*` termasuk colors, themes, dimens dan strings, `res/color`, `res/drawable`, `layout/activity_main.xml`, `layout-w840dp/activity_main.xml`, MainActivity dan KasaUiHelper |
| 2. Katalog dan keranjang | Di `app/src/main/java/com/nata/pos/demo/` periksa PosAppViewModel, ui/kasir/KasirFragment, KasirProductAdapter dan CartItemAdapter. Di res periksa layout/fragment_kasir.xml, layout-sw600dp/fragment_kasir.xml, item_kasir_product.xml, item_cart.xml dan view_cart_panel.xml. Sesuaikan jumlah kolom dengan lebar katalog setelah panel kanan. |
| 3. Foto produk | ui/barang/BarangFragment, InventoryProductAdapter, layout/dialog_product_form.xml, item_inventory_product.xml. Periksa ProductEntity, ProductWithUnits, InventoryRepository, PosDatabase dan LocalBackupService di pos-core. |
| 4. Pemindai dan regresi | ui/common/BarcodeSheet, dialog_barcode_scanner.xml, KasirFragment.tryBarcodeScan, ProductDao, BarcodeDebouncer, CartState, BarcodeReaderTest dan StressAndRegressionTest. Periksa juga Riwayat, Profil, laporan, impor, cetak dan backup setelah perubahan tema. |

Simpan foto secara lokal dan persisten, misalnya melalui pemilih gambar sistem dan salinan terkontrol di penyimpanan privat. Muat thumbnail di luar thread UI, bersihkan tampilan saat RecyclerView menggunakan ulang sel. Batalkan edit tanpa kehilangan foto lama. Jika file hilang, kembali ke tampilan tanpa foto. Periksa ekspor, impor dan pemulihan di perangkat lain. Jika mengubah Room, buat migrasi eksplisit dari skema saat ini (v3 saat panduan dibuat), uji data lama tanpa foto, pertahankan FTS4 beserta trigger dan dukungan backup lama. Jangan gunakan migrasi destruktif.

Pertahankan transaksi lokal atomik, nilai uang long, stok int, HPP snapshot, hak MASTER/KASIR, audit harga dan stok, arsip dan void. Gunakan logika keranjang yang sudah ada. Jangan menggandakan hitungan bisnis di adapter.

## Verifikasi sebelum serah terima

Jalankan dari root proyek pada PowerShell dengan JDK 17 dan Android SDK yang sesuai. Perintah terakhir membutuhkan emulator atau perangkat uji.

```powershell
.\gradlew.bat :pos-core:testDebugUnitTest :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

- Bandingkan screenshot HP 360–411 dp, tablet sw600dp dan layar lebar 840dp ke atas dengan PNG. Periksa rotasi, font besar, tema sistem gelap di tablet, keyboard, margin sistem dan nama panjang.
- Uji foto ada, kosong, diganti dan dihapus pada produk satu, dua dan tiga satuan. Tutup lalu buka aplikasi. Pastikan data tetap ada dan foto tidak tertukar saat menggulir.
- Uji 09/10 dengan 1 dus mi Rp130.000 dan 1 botol minyak Rp18.000. Harapkan 2 item dan Rp148.000. Tambah satu botol untuk skenario 05/07 menjadi 3 item dan Rp166.000. Jika stok awal mi 80 dan isi dus 40, setelah checkout pertama tersisa 40 bungkus. Jalankan tiap skenario dengan data uji terpisah.
- Coba 1 dus + 1 bungkus mi dalam satu transaksi. Total Rp133.500, stok 80 menjadi 39. Coba tambah dus kedua sebelum checkout dan pastikan sistem menolak kelebihan stok. Uji pindah mode dan koreksi jumlah.
- Uji pencarian cepat, pemindaian berulang, barcode asing, kamera ditolak, perangkat offline, checkout, kasbon, void, cetak, backup/restore dan migrasi. Gunakan data uji. Rekam hasil aktual, screenshot, kegagalan dan hal yang belum bisa diuji secara terpisah.
