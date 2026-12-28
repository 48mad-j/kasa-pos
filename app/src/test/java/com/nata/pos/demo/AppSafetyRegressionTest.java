package com.nata.pos.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;
import com.nata.pos.demo.ui.common.StoreMediaHelper;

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
}
