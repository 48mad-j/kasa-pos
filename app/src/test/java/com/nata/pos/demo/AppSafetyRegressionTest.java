package com.nata.pos.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.mlkit.vision.barcode.common.Barcode;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;
import com.nata.pos.demo.ui.common.ProductFormDialogHelper;
import com.nata.pos.demo.ui.common.StoreMediaHelper;
import com.nata.pos.demo.ui.transaksi.TransactionAdapter;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Stress test & regression test untuk lapisan aplikasi (:app):
 * anti-OOM file reader, cache invalidation media, konkurensi KasaDiagnosticsLog, dan helper UI.
 */
public class AppSafetyRegressionTest {

    @Test
    public void readUtf8Bounded_enforcesSizeCapToPreventOom() throws Exception {
        byte[] okData = "Halo POS NATA UTF-8 Indonesia!".getBytes(StandardCharsets.UTF_8);
        String decoded = PosAppViewModel.readUtf8Bounded(new ByteArrayInputStream(okData), 1024);
        assertEquals("Halo POS NATA UTF-8 Indonesia!", decoded);

        // Stream tepat di batas maksimum harus berhasil
        byte[] exactLimit = new byte[1024];
        for (int i = 0; i < exactLimit.length; i++) exactLimit[i] = 'A';
        assertEquals(1024, PosAppViewModel.readUtf8Bounded(new ByteArrayInputStream(exactLimit), 1024).length());

        // Stream melebihi batas 1 byte saja wajib langsung berhenti & melempar IOException (anti-OOM!)
        byte[] overLimit = new byte[1025];
        for (int i = 0; i < overLimit.length; i++) overLimit[i] = 'B';
        try {
            PosAppViewModel.readUtf8Bounded(new ByteArrayInputStream(overLimit), 1024);
            fail("Berkas melebihi batas maksimum wajib ditolak agar tidak OOM!");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("melebihi batas aman"));
        }
    }

    @Test
    public void storeMediaHelper_mediaVersionKeyChangesWhenFileOverwritten() throws Exception {
        assertNull(StoreMediaHelper.getMediaVersionKey(null));
        assertNull(StoreMediaHelper.getMediaVersionKey("   "));

        File tmp = File.createTempFile("qris_test_", ".png");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(new byte[]{1, 2, 3, 4});
            }
            String key1 = StoreMediaHelper.getMediaVersionKey(tmp.getAbsolutePath());
            assertNotNull(key1);

            // Timpa file dengan ukuran berbeda (simulasi ganti gambar QRIS/Logo dengan path sama)
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9});
            }
            String key2 = StoreMediaHelper.getMediaVersionKey(tmp.getAbsolutePath());
            assertNotEquals("Version key wajib berubah saat file QRIS/Logo ditimpa!", key1, key2);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    @Test
    public void stress_kasaDiagnosticsLog_10Threads5000Writes_bounded80AndThreadSafe() throws Exception {
        KasaDiagnosticsLog.clear();
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<Throwable>> futures = new ArrayList<>();

        for (int t = 0; t < 10; t++) {
            final int tid = t;
            futures.add(pool.submit(() -> {
                try {
                    gate.await();
                    for (int i = 0; i < 500; i++) {
                        KasaDiagnosticsLog.log(
                                i % 3 == 0 ? KasaDiagnosticsLog.Category.ASYNC : KasaDiagnosticsLog.Category.ACTION,
                                "Event T" + tid + "-" + i,
                                i % 5 == 0);
                        if (i % 50 == 0) {
                            List<KasaDiagnosticsLog.Entry> snap = KasaDiagnosticsLog.snapshot();
                            assertTrue("Jumlah log tidak boleh melebihi 80!", snap.size() <= 80);
                            KasaDiagnosticsLog.errorCount();
                        }
                    }
                    return null;
                } catch (Throwable err) {
                    return err;
                }
            }));
        }

        gate.countDown();
        for (Future<Throwable> f : futures) {
            Throwable err = f.get(20, TimeUnit.SECONDS);
            assertNull("Concurrency exception pada KasaDiagnosticsLog: " + err, err);
        }
        pool.shutdownNow();

        assertEquals(80, KasaDiagnosticsLog.snapshot().size());
        KasaDiagnosticsLog.clear();
        assertEquals(0, KasaDiagnosticsLog.snapshot().size());
    }

    @Test
    public void mainActivity_extractInitials_handlesEdgeCasesSafely() {
        assertEquals("TJ", MainActivity.extractInitials("Toko Jaya Sembako"));
        assertEquals("KS", MainActivity.extractInitials(""));
        assertEquals("KS", MainActivity.extractInitials("!!! (Demo) ---"));
        assertEquals("A", MainActivity.extractInitials("A"));
        assertEquals("AB", MainActivity.extractInitials("Abadi"));
        assertEquals("TK", MainActivity.extractInitials("Toko (Cabang 1) Karya"));
    }

    @Test
    public void storeMediaHelper_extractPackageSizeCue_parsesOnlyRealWeightAndVolume() {
        assertEquals("1 kg", StoreMediaHelper.extractPackageSizeCue("Gula Pasir 1 kg"));
        assertEquals("600 ml", StoreMediaHelper.extractPackageSizeCue("Air Mineral 600 ml"));
        assertEquals("1 L", StoreMediaHelper.extractPackageSizeCue("Minyak Goreng 1L"));
        assertEquals("85 g", StoreMediaHelper.extractPackageSizeCue("Indomie Goreng 85gr"));
        assertNull(StoreMediaHelper.extractPackageSizeCue("Es Kopi Susu"));
        assertNull(StoreMediaHelper.extractPackageSizeCue("Roti Bakar Cokelat"));
        assertNull(StoreMediaHelper.extractPackageSizeCue(""));
        assertNull(StoreMediaHelper.extractPackageSizeCue(null));
    }

    @Test
    public void productFormDialogHelper_formatsIsoAndDisplayExpiryDatesCleanly() {
        assertEquals("2026-12-30", ProductFormDialogHelper.toIsoDate(2026, 11, 30));
        assertEquals("2027-01-05", ProductFormDialogHelper.toIsoDate(2027, 0, 5));
        assertEquals("30 Des 2026", ProductFormDialogHelper.formatExpiryDisplay("2026-12-30"));
        assertEquals("5 Jan 2027", ProductFormDialogHelper.formatExpiryDisplay("2027-01-05"));
        assertEquals("", ProductFormDialogHelper.formatExpiryDisplay(null));
        assertEquals("", ProductFormDialogHelper.formatExpiryDisplay("   "));
    }

    @Test
    public void barcodeSheet_prioritizesRetail1dFormatsOverPromoQr() {
        assertTrue(com.nata.pos.demo.ui.common.BarcodeSheet.isRetail1dFormat(Barcode.FORMAT_EAN_13));
        assertTrue(com.nata.pos.demo.ui.common.BarcodeSheet.isRetail1dFormat(Barcode.FORMAT_EAN_8));
        assertTrue(com.nata.pos.demo.ui.common.BarcodeSheet.isRetail1dFormat(Barcode.FORMAT_UPC_A));
        assertTrue(com.nata.pos.demo.ui.common.BarcodeSheet.isRetail1dFormat(Barcode.FORMAT_CODE_128));
        assertTrue(!com.nata.pos.demo.ui.common.BarcodeSheet.isRetail1dFormat(Barcode.FORMAT_QR_CODE));
    }

    @Test
    public void productFormDialogHelper_calculateBulkQuarterSpec_computesExactUnitsAndWarungRounding() {
        // Gula modal Rp16.000/kg, jual Rp17.500/kg, stok 10 kg
        ProductFormDialogHelper.BulkQuarterSpec gula =
                ProductFormDialogHelper.calculateBulkQuarterSpec(16_000L, 17_500L, 10);
        assertEquals(4_000L, gula.costPerQuarter);
        assertEquals(4_500L, gula.sellPerQuarter);
        assertEquals(9_000L, gula.sellPerHalf);
        assertEquals(17_500L, gula.sellPerKg);
        assertEquals(40, gula.stockQuarters);
        assertEquals(8, gula.minStockQuarters);

        // Harga bulat kelipatan 4 (Rp16.000/kg) tidak dibulatkan naik
        ProductFormDialogHelper.BulkQuarterSpec exact =
                ProductFormDialogHelper.calculateBulkQuarterSpec(14_000L, 16_000L, 5);
        assertEquals(3_500L, exact.costPerQuarter);
        assertEquals(4_000L, exact.sellPerQuarter);
        assertEquals(8_000L, exact.sellPerHalf);
        assertEquals(16_000L, exact.sellPerKg);
        assertEquals(20, exact.stockQuarters);

        // Nilai nol atau negatif dinormalisasi aman
        ProductFormDialogHelper.BulkQuarterSpec zero =
                ProductFormDialogHelper.calculateBulkQuarterSpec(-100L, 0L, -3);
        assertEquals(0L, zero.costPerQuarter);
        assertEquals(0L, zero.sellPerQuarter);
        assertEquals(0L, zero.sellPerHalf);
        assertEquals(0, zero.stockQuarters);
    }

    @Test
    public void productFormDialogHelper_parseBoundedNonNegativeInt_preventsSilentOverflow() {
        assertEquals(0, ProductFormDialogHelper.parseBoundedNonNegativeInt("", "Stok"));
        assertEquals(0, ProductFormDialogHelper.parseBoundedNonNegativeInt("0", "Stok"));
        assertEquals(1500, ProductFormDialogHelper.parseBoundedNonNegativeInt("1.500", "Stok"));
        assertEquals(Integer.MAX_VALUE,
                ProductFormDialogHelper.parseBoundedNonNegativeInt(String.valueOf(Integer.MAX_VALUE), "Stok"));

        String[] invalidInputs = {"2147483648", "999999999999", "-1", "abc"};
        for (String bad : invalidInputs) {
            try {
                ProductFormDialogHelper.parseBoundedNonNegativeInt(bad, "Jumlah stok");
                fail("Input tidak valid/overflow wajib ditolak: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("Jumlah stok"));
            }
        }
    }

    @Test
    public void transactionAdapter_resolveStatusKind_distinguishesPaidAndUnpaidKasbonAndVoid() {
        TransactionEntity cashTrx = new TransactionEntity(
                "t-1", "s-1", "INV-1", "u-1", "2026-11-25T03:00:00Z",
                10_000L, 10_000L, 10_000L, PosConstants.PaymentMethod.TUNAI);
        assertEquals(TransactionAdapter.StatusKind.COMPLETED,
                TransactionAdapter.resolveStatusKind(cashTrx, null));

        TransactionEntity kasbonTrx = new TransactionEntity(
                "t-2", "s-1", "INV-2", "u-1", "2026-11-25T03:00:00Z",
                50_000L, 50_000L, 0L, PosConstants.PaymentMethod.KASBON);
        KasbonRecordEntity unpaid = new KasbonRecordEntity("k-1", "s-1", "t-2", "Bu Ani", 50_000L);
        unpaid.paidDebt = 20_000L;
        unpaid.status = PosConstants.KasbonStatus.BELUM_LUNAS;
        assertEquals(TransactionAdapter.StatusKind.KASBON_UNPAID,
                TransactionAdapter.resolveStatusKind(kasbonTrx, unpaid));

        KasbonRecordEntity paid = new KasbonRecordEntity("k-1", "s-1", "t-2", "Bu Ani", 50_000L);
        paid.paidDebt = 50_000L;
        paid.status = PosConstants.KasbonStatus.LUNAS;
        assertEquals(TransactionAdapter.StatusKind.KASBON_PAID,
                TransactionAdapter.resolveStatusKind(kasbonTrx, paid));

        kasbonTrx.status = PosConstants.TransactionStatus.VOID;
        assertEquals(TransactionAdapter.StatusKind.VOID,
                TransactionAdapter.resolveStatusKind(kasbonTrx, unpaid));
    }

    @Test
    public void storeMediaHelper_deleteDirectoryContentsQuietly_cleansOrphanMediaFiles() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("kasa_media_cleanup_").toFile();
        File f1 = new File(dir, "logo.png");
        File f2 = new File(dir, "prod_123.jpg");
        try {
            assertTrue(f1.createNewFile());
            assertTrue(f2.createNewFile());
            assertEquals(2, dir.listFiles().length);

            StoreMediaHelper.deleteDirectoryContentsQuietly(dir);
            assertEquals(0, dir.listFiles().length);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f1.delete();
            //noinspection ResultOfMethodCallIgnored
            f2.delete();
            //noinspection ResultOfMethodCallIgnored
            dir.delete();
        }
    }

    @Test
    public void splashGifView_computeFitDimensions_preserves16x9RatioAcrossScreenBounds() {
        // Portrait phone width 360px, tall height
        int[] phone = com.nata.pos.demo.ui.common.SplashGifView.computeFitDimensions(640, 360, 360, 800);
        assertEquals(360, phone[0]);
        assertEquals(203, phone[1]);

        // Landscape short height cap 180px -> width scales down to maintain 16:9
        int[] landscape = com.nata.pos.demo.ui.common.SplashGifView.computeFitDimensions(640, 360, 460, 180);
        assertEquals(320, landscape[0]);
        assertEquals(180, landscape[1]);

        // Degenerate zero bounds clamp safely to >= 1
        int[] zero = com.nata.pos.demo.ui.common.SplashGifView.computeFitDimensions(0, 0, 0, 0);
        assertEquals(1, zero[0]);
        assertEquals(1, zero[1]);
    }
}
