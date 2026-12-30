# KASA POS — Usulan desain kasir

Desain KASA menyesuaikan cara kasir memilih barang. Daftar menonjolkan nama dan satuan, grid membantu mengenali produk lewat foto, dan mode pindai mengutamakan pengecekan transaksi.

Gambar sebelum berasal dari simulasi lokal KASA di docs/preview, bukan tangkapan layar APK. Gambar sesudah adalah mockup ImageGen. Produk dan harga merupakan contoh. Skenario uji belum dijalankan.

## Identitas visual

Biru Android `#1D63ED` berganti menjadi aksen jingga `#E63A00`, tombol utama `#C83200` dan latar hangat `#FAF8F5`. Palet mengacu pada Tabetei. Tablet tetap terang.

Tim perlu memilih tampilan awal untuk tiap toko dan menentukan cara kasir berpindah mode tanpa kehilangan isi keranjang. Foto tetap opsional saat menambah atau mengedit barang.

## 01 — Daftar menu di ponsel

Kedai dan kafe

### Sebelum

![Pratinjau lama](phone.png)

Di pratinjau lama, daftar dimulai dengan deretan Sering dibeli. Pencarian dan tombol Scan berada di bawah katalog.

### Sesudah (usulan)

![Daftar menu di ponsel](KASA-Mockup/01-Kasir-Daftar.png)

Kolom pencarian dan pemindai pindah ke atas. Setiap baris memuat nama, stok, harga dan pengatur jumlah. Total dan tombol Bayar tetap di bawah.

**Skenario uji**  Pesan satu Es Kopi Susu dan satu Roti Bakar. Pastikan kasir bisa memeriksa total Rp33.000 dan mengurangi jumlah dengan satu tangan.

## 02 — Katalog foto di ponsel

Kedai dan kafe

### Sebelum

![Pratinjau lama](phone.png)

Daftar lama mengandalkan nama barang. Untuk membedakan menu, kasir membaca setiap baris atau memilih kategori.

### Sesudah (usulan)

![Katalog foto di ponsel](KASA-Mockup/02-Kasir-Grid.png)

Dua kolom foto membantu kasir mengenali menu. Harga dan jumlah berada di bawah foto. Ikon di sisi kategori menawarkan jalan kembali ke daftar.

**Skenario uji**  Ganti tampilan dari daftar ke grid ketika keranjang berisi dua item. Jumlah dan total Rp33.000 harus tetap sama.

## 03 — Katalog dan keranjang di tablet

Kedai dan kafe

### Sebelum

![Pratinjau lama](wide.png)

Pratinjau lebar sudah memisahkan katalog dan nota. Kasir meninjau belanja dan pembayaran melalui dua tab di panel kanan.

### Sesudah (usulan)

![Katalog dan keranjang di tablet](KASA-Mockup/03-Kasir-Tablet.png)

Katalog memakai tiga kolom foto. Keranjang tetap terlihat di kanan dengan jumlah, diskon, total dan tombol Bayar. Latar kedua panel tetap terang.

**Skenario uji**  Kurangi satu Roti Bakar dari pesanan. Periksa apakah kasir langsung melihat perubahan dari Rp33.000 menjadi Rp18.000.

## 04 — Foto opsional saat menambah barang

Pemilik dan pengelola stok

### Sebelum

![Pratinjau lama](form.png)

Formulir lama mengelompokkan identitas barang, harga dan stok. Bagian awal formulir belum menyediakan tempat untuk foto.

### Sesudah (usulan)

![Foto opsional saat menambah barang](KASA-Mockup/04-Tambah-Barang.png)

Pemilik bisa melewati Tambah foto. Nama, barcode, kategori, harga dan stok tetap bisa diisi. Usulan yang sama berlaku saat mengedit barang.

**Skenario uji**  Simpan produk tanpa foto, lalu tambahkan dan hapus foto saat mengedit. Pastikan harga, stok dan barcode tidak berubah. Pertahankan opsi simpan beruntun untuk input massal.

## 05 — Eceran dan dus di ponsel

Toko kelontong

### Sebelum

![Pratinjau lama](phone.png)

Pratinjau lama sudah menyediakan tombol Botol dan Dus pada baris yang sama. Harga dan jumlah terpilih menggunakan teks kecil.

### Sesudah (usulan)

![Eceran dan dus di ponsel](KASA-Retail/05-HP-Kelontong.png)

Setiap satuan mendapat ruang sendiri. Warna jingga muda menandai pilihan kasir. Stok tetap memakai satuan dasar agar mudah dibandingkan.

**Skenario uji**  Satu dus mi dan dua botol minyak berjumlah Rp166.000. Usulan revisi untuk label minyak adalah “2 × Rp18.000” agar harga satuan tidak terbaca sebagai total.

## 06 — Katalog dengan sebagian foto

Toko retail

### Sebelum

![Pratinjau lama](phone.png)

Semua barang tampil dalam baris teks. Nama dan keterangan satuan menjadi petunjuk untuk mengenali kemasan.

### Sesudah (usulan)

![Katalog dengan sebagian foto](KASA-Retail/06-HP-Retail.png)

Foto kemasan dapat berdampingan dengan keterangan berat dan stok. Gula 1 kg dan beras 5 kg tetap punya informasi yang berguna tanpa foto.

**Skenario uji**  Bandingkan dua barang dengan berat sama. Periksa apakah nama dan harga cukup jelas. Untuk barang tanpa informasi berat, tampilkan satuan jual dan stok.

## 07 — Penjualan grosir di tablet

Grosir dan distributor

### Sebelum

![Pratinjau lama](wide.png)

Katalog lama memuat tombol satuan di bawah nama barang. Panel nota di kanan menampilkan barang, jumlah dan diskon.

### Sesudah (usulan)

![Penjualan grosir di tablet](KASA-Retail/07-Tablet-Grosir.png)

Pilihan eceran dan dus sejajar dengan nama barang. Keranjang menampilkan isi dus dan subtotal per baris sehingga kasir bisa memeriksa konversi.

**Skenario uji**  Cocokkan satu dus isi 40 bungkus seharga Rp130.000 dengan dua botol minyak seharga Rp36.000. Total harus Rp166.000.

## 08 — Pemindaian barcode di tablet

Minimarket

### Sebelum

![Pratinjau lama](wide.png)

Pada pratinjau lebar, katalog mengisi sebagian besar layar. Kasir melihat barang yang sudah masuk melalui panel nota di sebelah kanan.

### Sesudah (usulan)

![Pemindaian barcode di tablet](KASA-Retail/08-Tablet-Minimarket.png)

Tabel transaksi menggantikan katalog. Kolom pindai dan cari berada di atas. Sorotan menandai barang terakhir. Total dan pilihan pembayaran tetap terlihat di kanan.

**Skenario uji**  Pindai delapan produk dengan total 15 item senilai Rp100.000. Coba koreksi jumlah, hapus satu baris dan cari produk saat barcode tidak terbaca.
## 09 — Grid multi-satuan di HP

![Grid multi-satuan HP](KASA-Grid-Multisatuan/09-HP-Grid-Multisatuan.png)

Pada tampilan 05, kasir mengenali produk lewat nama dan stok. Di sini foto berada di atas kedua pilihan satuan. Kasir dapat memilih bungkus atau dus dari satu kartu. Satu dus mi dan satu botol minyak berjumlah Rp148.000.

## 10 — Grid multi-satuan di tablet

![Grid multi-satuan tablet](KASA-Grid-Multisatuan/10-Tablet-Grid-Multisatuan.png)

Katalog daftar pada tampilan 07 berubah menjadi tiga kolom foto. Satuan dan harga tetap terlihat. Keranjang kanan menunjukkan isi dus, jumlah, subtotal dan total. Periksa apakah kasir bisa beralih antara kedua tampilan tanpa kehilangan isi keranjang.

Lihat [panduan implementasi](README.md) untuk rincian perilaku dan pengujian.
