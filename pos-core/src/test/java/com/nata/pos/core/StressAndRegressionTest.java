package com.nata.pos.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.KasbonPaymentEntity;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;
import com.nata.pos.core.data.local.entity.LocalSettingEntity;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.SyncQueueEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.data.repository.AuthRepository;
import com.nata.pos.core.data.repository.CheckoutRepository;
import com.nata.pos.core.data.repository.InventoryRepository;
import com.nata.pos.core.data.repository.PosValidationException;
import com.nata.pos.core.data.repository.TransactionRepository;
import com.nata.pos.core.domain.BarcodeDebouncer;
import com.nata.pos.core.domain.CartItem;
import com.nata.pos.core.domain.CartManager;
import com.nata.pos.core.domain.CartState;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.domain.UnauthorizedRoleException;
import com.nata.pos.core.service.KasbonReceiptFormatter;
import com.nata.pos.core.service.KulakanFormatter;
import com.nata.pos.core.service.LocalBackupService;
import com.nata.pos.core.service.ProfitLossReportService;
import com.nata.pos.core.service.ReceiptFormatter;
import com.nata.pos.core.util.ChunkedQuery;
import com.nata.pos.core.util.CsvParser;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.PinHasher;
import com.nata.pos.core.util.TimeProvider;
import com.nata.pos.core.util.UnitConverter;
import com.nata.pos.core.util.UuidGenerator;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Suite Stress Test (volume tinggi, konkurensi multi-thread WAL, FTS4, anti-ANR)
 * dan Regression Test untuk seluruh temuan Critical/High/Medium hasil code review.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class StressAndRegressionTest {
    private Context context;
    private PosDatabase db;
    private AtomicReference<Instant> clock;
    private TimeProvider fakeTime;

    private AuthRepository authRepo;
    private InventoryRepository inventoryRepo;
    private CheckoutRepository checkoutRepo;
    private TransactionRepository transactionRepo;
    private ProfitLossReportService reportService;
    private LocalBackupService backupService;

    private StoreEntity store;
    private UserEntity master;
    private UserEntity kasir;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        db = PosDatabase.createInMemory(context);
        clock = new AtomicReference<>(Instant.parse("2026-11-25T03:00:00.250Z"));
        fakeTime = clock::get;

        authRepo = new AuthRepository(db, fakeTime);
        inventoryRepo = new InventoryRepository(db, fakeTime);
        checkoutRepo = new CheckoutRepository(db, fakeTime, ZoneOffset.UTC);
        transactionRepo = new TransactionRepository(db, fakeTime, ZoneOffset.UTC);
        reportService = new ProfitLossReportService(db, ZoneOffset.UTC);
        backupService = new LocalBackupService(db, fakeTime);

        store = authRepo.completeFirstTimeSetup(
                "Toko Stress Test",
                "Bos Utama",
                "1234",
                "Nama jalan?",
                "Sudirman",
                PosConstants.PlanType.FREE,
                "Kasir A",
                "5678");
        master = db.userDao().getActiveForStoreByRole(store.storeId, PosConstants.UserRole.MASTER).get(0);
        kasir = db.userDao().getActiveForStoreByRole(store.storeId, PosConstants.UserRole.KASIR).get(0);
    }

    @After
    public void tearDown() {
        db.close();
    }

    // =========================================================================
    // 1. STRESS TESTS: VOLUME TINGGI, FTS4 O(log N), KONKURENSI WAL & CART
    // =========================================================================

    @Test
    public void catalogBeyond250_preservesCartAndFindsMiddleOfNameAndBarcode() {
        String now = fakeTime.nowUtcIso8601();
        List<ProductEntity> products = new ArrayList<>();
        List<ProductUnitEntity> units = new ArrayList<>();
        for (int i = 0; i < 252; i++) {
            String id = UuidGenerator.nextUuidV4();
            ProductEntity product = new ProductEntity(id, store.storeId,
                    i == 251 ? "Zaitun Indomie" : "Barang " + i, 1000L, 2000L);
            product.barcode = "000100" + i;
            product.stockQty = i == 250 ? 0 : i == 251 ? 2 : 40;
            product.minStock = 5;
            product.updatedAt = now;
            products.add(product);
            ProductUnitEntity unit = new ProductUnitEntity(UuidGenerator.nextUuidV4(), id, "Pcs", 1, 2000L, true);
            unit.updatedAt = now;
            units.add(unit);
        }
        var dao = db.productDao();
        dao.insertProducts(products);
        dao.insertUnits(units);
        List<ProductWithUnits> all = dao.activeCatalog(store.storeId);
        assertEquals(252, all.size());
        assertEquals(1, all.stream().filter(p -> p.product.stockQty == 0).count());
        assertEquals(1, all.stream().filter(p -> p.product.stockQty > 0 && p.product.stockQty <= p.product.minStock).count());
        var match = dao.searchProductsWithUnitsFts(store.storeId, "DOMI", -1);
        assertEquals(1, match.size());
        assertEquals("000100251", match.get(0).product.barcode);
        assertEquals(1, dao.searchProductsFts(store.storeId, "100251", -1).size());
        CartManager cart = new CartManager();
        assertTrue(cart.addItem(match.get(0).product, match.get(0).getBaseUnitEntry(), 1).success);
        Map<String, ProductWithUnits> catalog = new HashMap<>();
        for (ProductWithUnits p : all) catalog.put(p.product.productId, p);
        assertEquals(0, cart.reconcileWithCatalog(catalog));
        assertEquals(2000L, cart.getState().getTotalAmount());
        assertEquals(1, dao.searchProductsFts(store.storeId, "indom", -1).size());
        assertTrue(dao.searchProductsFts("other-store", "domi", -1).isEmpty());
    }

    @Test
    public void stress_highVolumeCatalog2000Products_fts4Search_chunkedQuery_andFastBackupRestore() {
        final int productCount = 2000;
        List<ProductEntity> products = new ArrayList<>(productCount);
        List<ProductUnitEntity> units = new ArrayList<>(productCount * 2);
        List<String> allIds = new ArrayList<>(productCount);
        String nowIso = fakeTime.nowUtcIso8601();

        for (int i = 0; i < productCount; i++) {
            String pid = UuidGenerator.nextUuidV4();
            allIds.add(pid);
            ProductEntity p = new ProductEntity(
                    pid,
                    store.storeId,
                    (i % 20 == 0 ? "Indomie Spesial #" : "Produk Sembako #") + i,
                    2_000L + (i % 50) * 100L,
                    3_000L + (i % 50) * 100L);
            p.barcode = String.format("8991000%06d", i);
            p.category = (i % 3 == 0) ? "Sembako" : ((i % 3 == 1) ? "Minuman" : "Snack");
            p.baseUnit = "Pcs";
            p.stockQty = (i % 4 == 0) ? 2 : 50; // 500 produk stok menipis (<= minStock=5)
            p.minStock = 5;
            p.updatedAt = nowIso;
            products.add(p);

            ProductUnitEntity base = new ProductUnitEntity(
                    UuidGenerator.nextUuidV4(), pid, "Pcs", 1, p.sellPrice, true);
            base.updatedAt = nowIso;
            units.add(base);

            ProductUnitEntity dus = new ProductUnitEntity(
                    UuidGenerator.nextUuidV4(), pid, "Dus", 40, p.sellPrice * 38L, false);
            dus.updatedAt = nowIso;
            units.add(dus);
        }

        long tInsert0 = System.nanoTime();
        db.runInTransaction(() -> {
            db.productDao().insertProducts(products);
            db.productDao().insertUnits(units);
        });
        long insertMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - tInsert0);
        assertTrue("Bulk insert 2000 produk + 4000 satuan terlalu lambat: " + insertMs + "ms", insertMs < 15_000);

        // O(1) SQL low-stock count badge (500 dari 2000)
        assertEquals(500, db.productDao().countLowStockProducts(store.storeId));

        // FTS4 search latency pada 2000 produk
        long tSearch0 = System.nanoTime();
        List<ProductWithUnits> ftsHits = db.productDao().searchProductsWithUnitsFts(store.storeId, "indomie spesial", 50);
        long searchMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - tSearch0);
        assertEquals(50, ftsHits.size());
        assertTrue("Pencarian FTS4 harus cepat (< 500ms di JVM): " + searchMs + "ms", searchMs < 500);

        // Punctuation-only query tidak boleh mengembalikan seluruh katalog
        assertTrue(db.productDao().searchProductsWithUnitsFts(store.storeId, "--- *** !!!", 50).isEmpty());
        // Wildcard SQL (% dan _) harus di-escape aman (tidak cocok semua produk)
        assertTrue(db.productDao().searchProductsWithUnitsFts(store.storeId, "%", 50).isEmpty());
        assertTrue(db.productDao().searchProductsWithUnitsFts(store.storeId, "_", 50).isEmpty());

        // ChunkedQuery pada 2000 ID (melewati batas 999 SQLite bind parameters!)
        List<ProductEntity> fetchedByChunk = ChunkedQuery.fetchInChunks(allIds, db.productDao()::getProductsByIds);
        assertEquals(productCount, fetchedByChunk.size());

        // Export -> Validate -> Restore 2000 produk (sebelumnya deleteAllProducts O(N^2) menyebabkan freeze/ANR!)
        long tBackup0 = System.nanoTime();
        String backupJson = backupService.exportBackupJson(store.storeId, master.userId, master.role);
        LocalBackupService.BackupValidationSummary summary = backupService.validateBackupJson(backupJson);
        assertEquals(productCount, summary.productCount);
        long tRestore0 = System.nanoTime();
        LocalBackupService.BackupRestoreResult restored =
                backupService.restoreBackupJson(backupJson, master.userId, master.role, "1234");
        long restoreMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - tRestore0);
        long totalBackupRestoreMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - tBackup0);

        assertEquals(store.storeId, restored.store.storeId);
        assertEquals(productCount, db.productDao().getActiveProducts(store.storeId).size());
        assertEquals(50, db.productDao().searchProductsWithUnitsFts(store.storeId, "indomie", 50).size());
        assertTrue("Restore 2000 produk (termasuk deleteAllProducts FTS4 O(log N)) terlalu lambat: " + restoreMs + "ms",
                restoreMs < 15_000);
        System.out.println("[STRESS-2000] insert=" + insertMs + "ms, ftsSearch=" + searchMs
                + "ms, restore=" + restoreMs + "ms, totalBackupRestore=" + totalBackupRestoreMs + "ms");
    }

    @Test
    public void stress_concurrentCartManagerFuzz_8Threads2000Ops_zeroRacesOrInvalidTotals() throws Exception {
        final int productCount = 20;
        List<ProductWithUnits> catalogList = new ArrayList<>();
        Map<String, ProductWithUnits> catalogMap = new HashMap<>();
        for (int i = 0; i < productCount; i++) {
            ProductEntity p = new ProductEntity("p-" + i, store.storeId, "Barang " + i, 5_000L, 10_000L + i * 500L);
            p.baseUnit = "Pcs";
            p.stockQty = 50;
            ProductUnitEntity pcs = new ProductUnitEntity("u-pcs-" + i, p.productId, "Pcs", 1, p.sellPrice, true);
            ProductUnitEntity dus = new ProductUnitEntity("u-dus-" + i, p.productId, "Dus", 10, p.sellPrice * 9L, false);
            ProductWithUnits pwu = new ProductWithUnits(p, Arrays.asList(pcs, dus));
            catalogList.add(pwu);
            catalogMap.put(p.productId, pwu);
        }

        final CartManager cart = new CartManager();
        final int threadCount = 8;
        final int opsPerThread = 250;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Throwable>> futures = new ArrayList<>();

        for (int t = 0; t < threadCount; t++) {
            final int seed = 1000 + t;
            futures.add(pool.submit(() -> {
                Random rng = new Random(seed);
                try {
                    startGate.await();
                    for (int op = 0; op < opsPerThread; op++) {
                        int action = rng.nextInt(7);
                        ProductWithUnits pwu = catalogList.get(rng.nextInt(productCount));
                        ProductUnitEntity unit = rng.nextBoolean() ? pwu.units.get(0) : pwu.units.get(1);
                        String key = pwu.product.productId + "::" + unit.unitId;

                        switch (action) {
                            case 0:
                                cart.addItem(pwu.product, unit, 1 + rng.nextInt(3));
                                break;
                            case 1:
                                cart.updateItemQty(key, rng.nextInt(5));
                                break;
                            case 2:
                                cart.setItemDiscount(key, rng.nextInt(5_000));
                                break;
                            case 3:
                                cart.setOrderDiscount(rng.nextInt(15_000));
                                break;
                            case 4:
                                cart.removeItem(key);
                                break;
                            case 5:
                                cart.reconcileWithCatalog(catalogMap);
                                break;
                            default:
                                CartState snap = cart.getState();
                                assertTrue(snap.getSubtotal() >= 0L);
                                assertTrue(snap.getTotalAmount() >= 0L);
                                assertTrue(snap.orderDiscount >= 0L);
                                Set<String> keys = new HashSet<>();
                                Map<String, Integer> baseUsed = new HashMap<>();
                                for (CartItem item : snap.items) {
                                    assertTrue("Duplikat kunci item di keranjang!", keys.add(item.getKey()));
                                    assertTrue(item.qty >= 1);
                                    assertTrue(item.getLineSubtotal() >= 0L);
                                    int sum = baseUsed.getOrDefault(item.product.productId, 0) + item.getBaseUnitsUsed();
                                    baseUsed.put(item.product.productId, sum);
                                    assertTrue("Stok terlampaui di keranjang!", sum <= item.product.stockQty);
                                }
                                break;
                        }
                    }
                    return null;
                } catch (Throwable err) {
                    return err;
                }
            }));
        }

        startGate.countDown();
        for (Future<Throwable> f : futures) {
            Throwable err = f.get(30, TimeUnit.SECONDS);
            assertNull("Race condition / exception pada CartManager: " + err, err);
        }
        pool.shutdownNow();
    }

    @Test
    public void stress_concurrentSqliteWalCheckoutStorm_andKasbonPaymentRace_exactAcidIntegrity() throws Exception {
        // Gunakan file-backed WAL database asli (PosDatabase.getInstance) untuk uji PRAGMA busy_timeout + WAL
        PosDatabase walDb = PosDatabase.getInstance(context);

        // Buktikan proteksi anti-ANR Room aktif pada DB produksi: akses dari main thread wajib ditolak!
        try {
            walDb.storeDao().getPrimaryStore();
            fail("Database produksi tidak boleh mengizinkan kueri di Main UI Thread (anti-ANR)!");
        } catch (IllegalStateException expectedAntiAnr) {
            assertTrue(expectedAntiAnr.getMessage() != null
                    && expectedAntiAnr.getMessage().toLowerCase().contains("main thread"));
        }

        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            // Setup di background thread (mengikuti aturan anti-ANR produksi)
            Future<Object[]> setupFuture = pool.submit(() -> {
                walDb.runInTransaction(() -> {
                    walDb.syncQueueDao().deleteAll();
                    walDb.kasbonDao().deleteAllPayments();
                    walDb.kasbonDao().deleteAllRecords();
                    walDb.stockLogDao().deleteAll();
                    walDb.transactionDao().deleteAllItems();
                    walDb.transactionDao().deleteAllTransactions();
                    walDb.productDao().deleteAllUnits();
                    walDb.productDao().deleteAllProducts();
                    walDb.userDao().deleteAll();
                    walDb.storeDao().deleteAll();
                    walDb.localSettingDao().deleteAll();
                });
                AuthRepository walAuth = new AuthRepository(walDb, fakeTime);
                InventoryRepository walInv = new InventoryRepository(walDb, fakeTime);
                StoreEntity walStore = walAuth.completeFirstTimeSetup(
                        "Toko WAL Storm", "Owner WAL", "1234", "Tanya?", "jawab",
                        PosConstants.PlanType.FREE, "Kasir WAL", "5678");
                UserEntity walMaster = walDb.userDao()
                        .getActiveForStoreByRole(walStore.storeId, PosConstants.UserRole.MASTER).get(0);
                ProductWithUnits limitedItem = walInv.saveProduct(new InventoryRepository.SaveProductInput(
                        walStore.storeId, walMaster.userId, walMaster.role, null,
                        "Minyak Promo Terbatas", "8995550001", "Sembako", "Botol",
                        15_000L, 20_000L, 50, 5, null, null));
                return new Object[]{walStore, walMaster, limitedItem};
            });
            Object[] setupRes = setupFuture.get(15, TimeUnit.SECONDS);
            StoreEntity walStore = (StoreEntity) setupRes[0];
            UserEntity walMaster = (UserEntity) setupRes[1];
            ProductWithUnits limitedItem = (ProductWithUnits) setupRes[2];
            ProductUnitEntity unit = limitedItem.getBaseUnitEntry();

            InventoryRepository walInv = new InventoryRepository(walDb, fakeTime);
            CheckoutRepository walCheckout = new CheckoutRepository(walDb, fakeTime, ZoneOffset.UTC);
            TransactionRepository walTrx = new TransactionRepository(walDb, fakeTime, ZoneOffset.UTC);

            // 6 thread menyerbu 80 transaksi checkout untuk produk yang stoknya HANYA 50!
            final int totalAttempts = 80;
            CountDownLatch startGate = new CountDownLatch(1);
            AtomicInteger successCount = new AtomicInteger(0);
            AtomicInteger rejectedStockCount = new AtomicInteger(0);
            List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());
            Set<String> invoiceNumbers = Collections.synchronizedSet(new HashSet<>());

            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < totalAttempts; i++) {
                tasks.add(() -> {
                    startGate.await();
                    try {
                        CheckoutRepository.CheckoutReceipt r = walCheckout.processCheckout(
                                new CheckoutRepository.CheckoutRequest(
                                        walStore.storeId, walMaster.userId, walMaster.role,
                                        Collections.singletonList(new CartItem(limitedItem.product, unit, 1, 0L)),
                                        PosConstants.PaymentMethod.TUNAI, 0L, 20_000L,
                                        null, null, null));
                        successCount.incrementAndGet();
                        assertTrue("Duplikat nomor struk!", invoiceNumbers.add(r.transaction.invoiceNo));
                    } catch (PosValidationException expectedOutOfStock) {
                        rejectedStockCount.incrementAndGet();
                    } catch (Throwable unexpected) {
                        unexpectedErrors.add(unexpected);
                    }
                    return null;
                });
            }

            long tStorm0 = System.nanoTime();
            List<Future<Void>> futures = new ArrayList<>();
            for (Callable<Void> task : tasks) futures.add(pool.submit(task));
            startGate.countDown();
            for (Future<Void> f : futures) f.get(45, TimeUnit.SECONDS);
            long stormMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - tStorm0);

            assertTrue("Terjadi error tak terduga (SQLITE_BUSY/UNIQUE/dll): " + unexpectedErrors,
                    unexpectedErrors.isEmpty());
            assertEquals("Harus tepat 50 checkout sukses!", 50, successCount.get());
            assertEquals("Harus tepat 30 checkout ditolak karena stok habis!", 30, rejectedStockCount.get());
            assertEquals(50, invoiceNumbers.size());

            // Verifikasi stok akhir & buat transaksi kasbon di background thread
            CheckoutRepository.CheckoutReceipt kasbonSale = pool.submit(() -> {
                ProductEntity afterStorm = walDb.productDao().getProductById(limitedItem.product.productId);
                assertNotNull(afterStorm);
                assertEquals("Stok akhir wajib tepat 0 (tidak boleh minus)!", 0, afterStorm.stockQty);
                assertEquals(50, walDb.transactionDao().getAllForStore(walStore.storeId).size());

                walInv.recordStockIn(walStore.storeId, limitedItem.product.productId, 10, 1, "Botol",
                        walMaster.userId, walMaster.role, "Isi ulang kasbon test");
                return walCheckout.processCheckout(
                        new CheckoutRepository.CheckoutRequest(
                                walStore.storeId, walMaster.userId, walMaster.role,
                                Collections.singletonList(new CartItem(limitedItem.product, unit, 5, 0L)),
                                PosConstants.PaymentMethod.KASBON, 0L, 0L,
                                "Pak Slamet", "0811223344", "Jl. Merdeka"));
            }).get(15, TimeUnit.SECONDS);
            assertNotNull(kasbonSale.kasbon);
            assertEquals(100_000L, kasbonSale.kasbon.totalDebt);

            // Uji balapan cicilan Kasbon: 5 thread serentak membayar Rp30.000 pada utang Rp100.000
            CountDownLatch kasbonGate = new CountDownLatch(1);
            AtomicInteger kasbonPayOk = new AtomicInteger(0);
            AtomicInteger kasbonPayRejected = new AtomicInteger(0);
            List<Future<Void>> kasbonFutures = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                kasbonFutures.add(pool.submit(() -> {
                    kasbonGate.await();
                    try {
                        walTrx.recordKasbonPayment(
                                walStore.storeId, kasbonSale.kasbon.kasbonId, 30_000L,
                                PosConstants.PaymentMethod.TUNAI, walMaster.userId, "Cicilan paralel");
                        kasbonPayOk.incrementAndGet();
                    } catch (PosValidationException expectedOverpay) {
                        kasbonPayRejected.incrementAndGet();
                    }
                    return null;
                }));
            }
            kasbonGate.countDown();
            for (Future<Void> f : kasbonFutures) f.get(30, TimeUnit.SECONDS);

            // Maksimal 3 x 30.000 = 90.000 yang boleh masuk; 2 pembayaran sisanya (ke-4 & ke-5) wajib ditolak!
            assertEquals(3, kasbonPayOk.get());
            assertEquals(2, kasbonPayRejected.get());
            TransactionRepository.KasbonWithDetails finalKasbon = pool.submit(
                    () -> walTrx.getKasbonDetail(walStore.storeId, kasbonSale.kasbon.kasbonId))
                    .get(15, TimeUnit.SECONDS);
            assertNotNull(finalKasbon);
            assertEquals(90_000L, finalKasbon.record.paidDebt);
            assertEquals(10_000L, finalKasbon.getRemainingDebt());
            assertEquals(PosConstants.KasbonStatus.BELUM_LUNAS, finalKasbon.record.status);
            System.out.println("[STRESS-WAL] 80 concurrent checkouts (6 threads)=" + stormMs + "ms, ok=50, rejected=30");
        } finally {
            pool.submit(() -> walDb.runInTransaction(() -> {
                walDb.syncQueueDao().deleteAll();
                walDb.kasbonDao().deleteAllPayments();
                walDb.kasbonDao().deleteAllRecords();
                walDb.stockLogDao().deleteAll();
                walDb.transactionDao().deleteAllItems();
                walDb.transactionDao().deleteAllTransactions();
                walDb.productDao().deleteAllUnits();
                walDb.productDao().deleteAllProducts();
                walDb.userDao().deleteAll();
                walDb.storeDao().deleteAll();
                walDb.localSettingDao().deleteAll();
            })).get(15, TimeUnit.SECONDS);
            pool.shutdownNow();
        }
    }

    @Test
    public void stress_concurrentDeviceIdAndBarcodeDebouncer() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch gate = new CountDownLatch(1);
        Set<String> deviceIds = Collections.synchronizedSet(new HashSet<>());
        List<Future<Void>> futures = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            futures.add(pool.submit(() -> {
                gate.await();
                deviceIds.add(authRepo.getOrCreateDeviceId());
                return null;
            }));
        }
        gate.countDown();
        for (Future<Void> f : futures) f.get(15, TimeUnit.SECONDS);
        assertEquals("Semua thread wajib mendapat 1 device_id konsisten!", 1, deviceIds.size());

        // 8 thread men-scan barcode identik secara bersamaan -> tepat 1 diterima dalam jendela 2000ms
        BarcodeDebouncer debouncer = new BarcodeDebouncer(2000L, fakeTime);
        CountDownLatch scanGate = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger(0);
        List<Future<Void>> scanFutures = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            scanFutures.add(pool.submit(() -> {
                scanGate.await();
                if (debouncer.shouldAccept("8990011223344")) {
                    accepted.incrementAndGet();
                }
                return null;
            }));
        }
        scanGate.countDown();
        for (Future<Void> f : scanFutures) f.get(15, TimeUnit.SECONDS);
        pool.shutdownNow();
        assertEquals(1, accepted.get());
    }

    // =========================================================================
    // 2. REGRESSION TESTS: SELURUH TEMUAN CRITICAL / HIGH / MEDIUM CODE REVIEW
    // =========================================================================

    @Test
    public void regression_authRecoverySecondLockout_changeMasterPinRbac_andStoreScopedCashierOps() {
        // 1. Recovery lockout putaran 1 (5x salah -> kunci 30 detik)
        for (int i = 0; i < 5; i++) {
            assertFalse(authRepo.resetMasterPinWithRecovery(store.storeId, "salah-1-" + i, "9999"));
        }
        try {
            authRepo.resetMasterPinWithRecovery(store.storeId, "sudirman", "9999");
            fail("Putaran 1 wajib terkunci setelah 5x salah");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("Coba lagi dalam"));
        }

        // 2. Lewati 31 detik, lalu salah 5x LAGI -> WAJIB terkunci putaran ke-2!
        // (Bug lama: RECOVERY_LOCKED_UNTIL tidak dihapus sehingga counter selalu reset ke 1!)
        clock.set(clock.get().plusSeconds(31));
        for (int i = 0; i < 5; i++) {
            assertFalse(authRepo.resetMasterPinWithRecovery(store.storeId, "salah-2-" + i, "9999"));
        }
        try {
            authRepo.resetMasterPinWithRecovery(store.storeId, "sudirman", "9999");
            fail("Putaran 2 wajib terkunci lagi setelah 5x salah baru!");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("Coba lagi dalam"));
        }

        // 3. changeMasterPin dipanggil dengan kasir.userId + PIN salah TIDAK boleh menaikkan failedAttempts Kasir!
        try {
            authRepo.changeMasterPin(kasir.userId, "0000", "9999");
            fail("Kasir wajib ditolak mengubah PIN Master");
        } catch (UnauthorizedRoleException expected) {
            assertTrue(expected.getMessage().contains("KASIR"));
        }
        UserEntity freshKasir = db.userDao().getById(kasir.userId);
        assertNotNull(freshKasir);
        assertEquals("failedAttempts Kasir tidak boleh berubah saat ditolak RBAC!", 0, freshKasir.failedAttempts);
        assertNull(freshKasir.lockedUntil);

        // 4. Cross-store / target Master tidak boleh dimutasi oleh setCashierActive / deleteCashierAccount
        try {
            authRepo.setCashierActive(master.userId, master.role, store.storeId, master.userId, false);
            fail("Akun Master tidak boleh dinonaktifkan lewat setCashierActive");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("Kasir"));
        }
        try {
            authRepo.deleteCashierAccount(master.userId, master.role, store.storeId, master.userId);
            fail("Akun Master tidak boleh dihapus lewat deleteCashierAccount");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("Kasir"));
        }
        assertTrue(db.userDao().getById(master.userId).isActive);

        // 5. Device code berbahaya (% / _) disanitasi sebelum disimpan
        StoreEntity updatedStore = authRepo.updateStoreProfile(
                master.userId, master.role, store.storeId,
                "Toko Bersih", "Jl. Aman", "0812", 5, "%_D-9!");
        assertEquals("D9", updatedStore.deviceCode);
    }

    @Test
    public void regression_checkoutOverflows_midnightSubSecondOrdering_andLegacyInvoiceSuffix() {
        ProductWithUnits mahal = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, null,
                "Barang Jumbo", null, "Umum", "Pcs",
                1_000L, 1_000L, 100, 1, null,
                Collections.singletonList(new InventoryRepository.ProductUnitDraft(null, "Kontainer", 1_500_000_000, 1_500_000_000L))));
        ProductUnitEntity kontainer = mahal.units.stream()
                .filter(u -> "Kontainer".equals(u.unitName)).findFirst().orElseThrow(AssertionError::new);

        // 1. Int overflow: 2 baris x 1_500_000_000 base unit = 3_000_000_000 > Integer.MAX_VALUE -> PosValidationException!
        try {
            checkoutRepo.processCheckout(new CheckoutRepository.CheckoutRequest(
                    store.storeId, master.userId, master.role,
                    Arrays.asList(
                            new CartItem(mahal.product, kontainer, 1, 0L),
                            new CartItem(mahal.product, kontainer, 1, 0L)),
                    PosConstants.PaymentMethod.TUNAI, 0L, Long.MAX_VALUE, null, null, null));
            fail("Overflow int jumlah satuan dasar wajib ditolak!");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("batas perhitungan"));
        }
        assertEquals(100, db.productDao().getProductById(mahal.product.productId).stockQty);

        // 2. Long overflow pada harga * qty -> PosValidationException (bukan subtotal negatif!)
        ProductWithUnits superMahal = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, null,
                "Emas Batangan", null, "Umum", "Pcs",
                1_000L, 6_000_000_000_000_000_000L, 10, 1, null, null));
        try {
            checkoutRepo.processCheckout(new CheckoutRepository.CheckoutRequest(
                    store.storeId, master.userId, master.role,
                    Collections.singletonList(new CartItem(superMahal.product, superMahal.getBaseUnitEntry(), 2, 0L)),
                    PosConstants.PaymentMethod.TUNAI, 0L, Long.MAX_VALUE, null, null, null));
            fail("Overflow long total nominal wajib ditolak!");
        } catch (PosValidationException | ArithmeticException expected) {
            // CartItem atau CheckoutRepository wajib menahan overflow
        }

        // 3. Legacy non-numeric invoice suffix "-0001-REV" + normal "-0002" tidak boleh bikin UNIQUE collision!
        ProductWithUnits normal = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, null,
                "Teh Botol", null, "Minuman", "Pcs",
                3_000L, 5_000L, 20, 2, null, null));
        db.transactionDao().insertTransaction(new TransactionEntity(
                "legacy-1", store.storeId, "NATA-D1-261125-0002", master.userId,
                fakeTime.nowUtcIso8601(), 5_000L, 5_000L, 5_000L, PosConstants.PaymentMethod.TUNAI));
        db.transactionDao().insertTransaction(new TransactionEntity(
                "legacy-2", store.storeId, "NATA-D1-261125-0001-REV", master.userId,
                fakeTime.nowUtcIso8601(), 5_000L, 5_000L, 5_000L, PosConstants.PaymentMethod.TUNAI));

        CheckoutRepository.CheckoutReceipt nextReceipt = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, master.userId, master.role,
                        Collections.singletonList(new CartItem(normal.product, normal.getBaseUnitEntry(), 1, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 5_000L, null, null, null));
        assertEquals("NATA-D1-261125-0003", nextReceipt.transaction.invoiceNo);

        // 4. Midnight sub-second UTC ordering: 00:00:00.500 WIB (17:00:00.500Z) WAJIB masuk query TODAY!
        ZoneId wib = ZoneId.of("Asia/Jakarta");
        clock.set(Instant.parse("2026-11-24T17:00:00.500Z")); // 25 Nov 2026 00:00:00.500 WIB
        CheckoutRepository wibCheckout = new CheckoutRepository(db, fakeTime, wib);
        TransactionRepository wibTrx = new TransactionRepository(db, fakeTime, wib);
        CheckoutRepository.CheckoutReceipt midnightSale = wibCheckout.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, master.userId, master.role,
                        Collections.singletonList(new CartItem(normal.product, normal.getBaseUnitEntry(), 1, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 5_000L, null, null, null));
        assertEquals("2026-11-24T17:00:00.500Z", midnightSale.transaction.trxDate);
        List<TransactionRepository.TransactionSummary> todayList =
                wibTrx.getTransactions(store.storeId, TransactionRepository.HistoryFilter.TODAY);
        boolean foundMidnight = false;
        for (TransactionRepository.TransactionSummary t : todayList) {
            if (midnightSale.transaction.trxId.equals(t.transaction.trxId)) foundMidnight = true;
        }
        assertTrue("Transaksi pukul 00:00:00.500 WIB wajib masuk daftar TODAY!", foundMidnight);
    }

    @Test
    public void regression_inventoryWholesalePriceAudit_preservedBaseUnitId_andNegativeKulakanRejected() {
        ProductWithUnits mie = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, null,
                "Mie Goreng", "899001", "Mie", "Pcs",
                2_500L, 3_500L, 50, 5, null,
                Collections.singletonList(new InventoryRepository.ProductUnitDraft(null, "Dus", 40, 130_000L))));
        String originalBaseUnitId = mie.getBaseUnitEntry().unitId;

        // Ubah HANYA harga grosir Dus (base sell/cost tidak berubah) -> BR-02 WAJIB mencatat PRICE_UPDATE!
        ProductWithUnits edited = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, kasir.userId, kasir.role, mie.product.productId,
                "Mie Goreng", "899001", "Mie", "Pcs",
                2_500L, 3_500L, 50, 5, null,
                Collections.singletonList(new InventoryRepository.ProductUnitDraft(null, "Dus", 40, 135_000L))));

        assertEquals("Base unitId wajib dipertahankan saat edit agar keranjang tidak basi!",
                originalBaseUnitId, edited.getBaseUnitEntry().unitId);

        List<StockPriceLogEntity> priceLogs = db.stockLogDao()
                .getRecentByAction(store.storeId, PosConstants.StockActionType.PRICE_UPDATE, 10);
        assertEquals("Perubahan harga grosir wajib menulis 1 log PRICE_UPDATE!", 1, priceLogs.size());
        assertTrue(priceLogs.get(0).note.contains("Dus"));

        // Negative kulakan qty wajib ditolak (tidak boleh mengurangi stok!)
        try {
            inventoryRepo.recordBulkRestockFromKulakan(
                    store.storeId,
                    Collections.singletonList(new InventoryRepository.KulakanRestockItem(mie.product.productId, -10)),
                    master.userId, master.role);
            fail("Jumlah kulakan negatif wajib ditolak!");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("negatif"));
        }
        assertEquals(50, db.productDao().getProductById(mie.product.productId).stockQty);

        // Duplikat productId pada daftar kulakan diagregasi atomik (10 + 5 = +15 -> 65)
        int updated = inventoryRepo.recordBulkRestockFromKulakan(
                store.storeId,
                Arrays.asList(
                        new InventoryRepository.KulakanRestockItem(mie.product.productId, 10),
                        new InventoryRepository.KulakanRestockItem(mie.product.productId, 5)),
                master.userId, master.role);
        assertEquals(1, updated);
        assertEquals(65, db.productDao().getProductById(mie.product.productId).stockQty);
    }

    @Test
    public void regression_voidMultiUnitProSync_singleProductSnapshotAndStockOverflowGuard() {
        // Beralih ke Plan PRO untuk menguji antrean sync_queue pada Void multi-satuan
        backupService.resetLocalStore(master.userId, master.role, "1234");
        StoreEntity proStore = authRepo.completeFirstTimeSetup(
                "Toko Void PRO", "Bos", "1234", "Tanya?", "jawab",
                PosConstants.PlanType.PRO, null, null);
        UserEntity proMaster = db.userDao().getActiveForStoreByRole(proStore.storeId, PosConstants.UserRole.MASTER).get(0);
        ProductWithUnits item = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                proStore.storeId, proMaster.userId, proMaster.role, null,
                "Air Mineral", null, "Minuman", "Botol",
                2_000L, 3_000L, 100, 5, null,
                Collections.singletonList(new InventoryRepository.ProductUnitDraft(null, "Dus", 24, 65_000L))));
        ProductUnitEntity botol = item.getBaseUnitEntry();
        ProductUnitEntity dus = item.units.stream().filter(u -> "Dus".equals(u.unitName)).findFirst().orElseThrow(AssertionError::new);

        // Jual 1 Dus (24) + 2 Botol (2) pada 1 nota -> stok sisa 74
        CheckoutRepository.CheckoutReceipt sale = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        proStore.storeId, proMaster.userId, proMaster.role,
                        Arrays.asList(
                                new CartItem(item.product, dus, 1, 0L),
                                new CartItem(item.product, botol, 2, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 100_000L, null, null, null));
        assertEquals(74, db.productDao().getProductById(item.product.productId).stockQty);

        db.syncQueueDao().deleteAll();
        transactionRepo.voidTransaction(sale.transaction.trxId, proMaster.userId, proMaster.role, "Salah input qty");
        assertEquals(100, db.productDao().getProductById(item.product.productId).stockQty);

        // Pastikan hanya ada 1 payload sync "products" (nilai akhir 100, bukan 2 entri balapan 98 & 100!)
        List<SyncQueueEntity> voidSync = db.syncQueueDao().getAllFifo();
        int productSyncEntries = 0;
        for (SyncQueueEntity q : voidSync) {
            if ("products".equals(q.entityType)) {
                productSyncEntries++;
                assertTrue("Payload sync produk harus berisi stok akhir 100!", q.payloadJson.contains("\"stockQty\":100"));
            }
        }
        assertEquals(1, productSyncEntries);

        // Uji proteksi overflow stok saat Void (stok sudah hampir Integer.MAX_VALUE)
        CheckoutRepository.CheckoutReceipt sale2 = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        proStore.storeId, proMaster.userId, proMaster.role,
                        Collections.singletonList(new CartItem(item.product, botol, 5, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 20_000L, null, null, null));
        db.productDao().updateStock(item.product.productId, Integer.MAX_VALUE - 2, PosConstants.SyncStatus.SYNCED, fakeTime.nowUtcIso8601());
        try {
            transactionRepo.voidTransaction(sale2.transaction.trxId, proMaster.userId, proMaster.role, "Coba overflow stok");
            fail("Overflow stok saat Void wajib melempar PosValidationException!");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("maksimum"));
        }
    }

    @Test
    public void regression_backupSecurity_clearsRecoverySettings_rejectsFloatSchemaAndMalformedTypes() {
        // Buat backup valid dari Store A
        String validBackup = backupService.exportBackupJson(store.storeId, master.userId, master.role);

        // 1. Float/overflow schema_version wajib ditolak dengan BackupException
        String currentSchemaToken = "\"schema_version\": " + PosDatabase.SCHEMA_VERSION;
        String floatSchema = validBackup.replace(currentSchemaToken, "\"schema_version\": 3.9");
        try {
            backupService.validateBackupJson(floatSchema);
            fail("schema_version desimal 3.9 wajib ditolak!");
        } catch (LocalBackupService.BackupException expected) {
            assertTrue(expected.getMessage().contains("schema_version"));
        }

        String overflowSchema = validBackup.replace(currentSchemaToken, "\"schema_version\": 4294967299");
        try {
            backupService.validateBackupJson(overflowSchema);
            fail("schema_version overflow integer wajib ditolak!");
        } catch (LocalBackupService.BackupException expected) {
            assertTrue(expected.getMessage().contains("schema_version"));
        }

        // 2. Malformed JSON types (tables berupa array bukan object) wajib melempar BackupException, bukan IllegalStateException!
        try {
            backupService.validateBackupJson("{\"schema_version\": 3, \"tables\": []}");
            fail("tables bertipe array wajib melempar BackupException!");
        } catch (LocalBackupService.BackupException expected) {
            assertNotNull(expected.getMessage());
        }

        // 3. Blank barcode "" dinormalisasi menjadi null (tidak crash partial unique index jika ada 2 produk!)
        String twoBlankBarcodesJson = "{"
                + "\"schema_version\": 3,"
                + "\"exported_at\": \"2026-11-25T03:00:00.000Z\","
                + "\"tables\": {"
                + "  \"stores\": [{\"storeId\": \"" + store.storeId + "\", \"storeName\": \"Toko B\"}],"
                + "  \"users\": [{\"userId\": \"" + master.userId + "\", \"storeId\": \"" + store.storeId
                + "\", \"fullName\": \"Bos B\", \"role\": \"MASTER\", \"pinHash\": \"" + master.pinHash
                + "\", \"pinSalt\": \"" + master.pinSalt + "\", \"isActive\": true}],"
                + "  \"products\": ["
                + "    {\"productId\": \"p-blank-1\", \"storeId\": \"" + store.storeId + "\", \"name\": \"Item 1\", \"barcode\": \"   \", \"costPrice\": 1000, \"sellPrice\": 2000, \"stockQty\": 5},"
                + "    {\"productId\": \"p-blank-2\", \"storeId\": \"" + store.storeId + "\", \"name\": \"Item 2\", \"barcode\": \"\", \"costPrice\": 1000, \"sellPrice\": 2000, \"stockQty\": 5}"
                + "  ]"
                + "}}";
        LocalBackupService.BackupRestoreResult restored =
                backupService.restoreBackupJson(twoBlankBarcodesJson, master.userId, master.role, "1234");
        assertEquals("Toko B", restored.store.storeName);
        assertNull(db.productDao().getProductById("p-blank-1").barcode);
        assertNull(db.productDao().getProductById("p-blank-2").barcode);

        // 4. Cross-store recovery takeover protection: RECOVERY_* lama wajib dihapus setelah restore!
        assertNull("RECOVERY_ANSWER_HASH dari toko lama wajib dibersihkan saat restore!",
                db.localSettingDao().getValue(PosConstants.LocalSettingKeys.RECOVERY_ANSWER_HASH));
        assertFalse("Jawaban recovery toko lama tidak boleh bisa me-reset PIN Master setelah restore!",
                authRepo.resetMasterPinWithRecovery(store.storeId, "Sudirman", "9999"));
    }

    @Test
    public void regression_profitLossDstBoundary_andCsvBannerFormulaProtection() {
        // America/Asuncion mengalami DST midnight gap pada 1 Oktober 2023 (00:00 lompat ke 01:00)
        ZoneId dstZone = ZoneId.of("America/Asuncion");
        ProfitLossReportService dstReportService = new ProfitLossReportService(db, dstZone);

        // Transaksi tepat 1 Oktober 2023 00:00:00 waktu lokal Asuncion (= 2023-10-01T04:00:00Z -> 01:00 PYST)
        Instant oct1Start = LocalDate.of(2023, 10, 1).atStartOfDay(dstZone).toInstant();
        db.transactionDao().insertTransaction(new TransactionEntity(
                "dst-trx-1", store.storeId, "NATA-D1-231001-0001", master.userId,
                TimeProvider.formatUtcIso8601(oct1Start), 50_000L, 50_000L, 50_000L, PosConstants.PaymentMethod.TUNAI));

        ProfitLossReportService.MonthlyProfitLossReport septReport =
                dstReportService.generateMonthlyReport(store.storeId, master.role, 2023, 9);
        ProfitLossReportService.MonthlyProfitLossReport octReport =
                dstReportService.generateMonthlyReport(store.storeId, master.role, 2023, 10);

        assertEquals("Transaksi 1 Okt tidak boleh bocor ke September!", 0, septReport.completedCount);
        assertEquals("Transaksi 1 Okt wajib masuk Oktober tepat 1x!", 1, octReport.completedCount);

        // Uji sanitasi CSV: banner === SHEET ... === harus diawali ' agar Excel tidak mengira formula #NAME?
        String threeSheet = ProfitLossReportService.buildFullThreeSheetCsv(octReport, dstZone);
        assertTrue(threeSheet.startsWith("\uFEFF"));
        assertTrue(threeSheet.contains("'=== SHEET 1: RINGKASAN LABA/RUGI ==="));
        assertTrue(threeSheet.contains("'=== SHEET 2: RINCIAN TRANSAKSI ==="));
        assertTrue(threeSheet.contains("'=== SHEET 3: STOK & PIUTANG KASBON ==="));

        // Leading whitespace sebelum formula (= / + / - / @) juga wajib dinetralkan!
        ProfitLossReportService.MonthlyProfitLossReport evilReport =
                new ProfitLossReportService.MonthlyProfitLossReport(
                        "  =HYPERLINK(\"http://evil\")", 2026, 11, "November 2026",
                        0L, 0L, 0L, 0L, 0L, 0, 0,
                        Collections.emptyList(), Collections.emptyList(),
                        Collections.emptyList(), Collections.emptyList());
        String summaryCsv = ProfitLossReportService.buildSummaryCsv(evilReport);
        assertTrue(summaryCsv.contains("'  =HYPERLINK"));
    }

    @Test
    public void regression_utilsAndFormatters_edgeCases() {
        // 1. CurrencyFormatter edge cases
        assertEquals("-Rp9.223.372.036.854.775.808", CurrencyFormatter.formatRupiah(Long.MIN_VALUE));
        assertEquals(Long.valueOf(15_000L), CurrencyFormatter.parseRupiah("15000.00"));
        assertEquals(Long.valueOf(15_000L), CurrencyFormatter.parseRupiah("Rp 15.000,00"));
        assertEquals(Long.valueOf(-15_000L), CurrencyFormatter.parseRupiah("Rp -15.000"));
        assertEquals(Long.valueOf(Long.MIN_VALUE), CurrencyFormatter.parseRupiah(Long.toString(Long.MIN_VALUE)));
        assertNull(CurrencyFormatter.parseRupiah("15abc000"));
        assertNull(CurrencyFormatter.parseRupiah("1.5e4"));
        assertEquals("D1", CurrencyFormatter.sanitizeDeviceCode("%%%___"));

        // 2. CsvParser mid-field quote (inch mark 2")
        String inchRow = "Pipa PVC 2\",899001,Bangunan,Batang,20000,25000,10,2,";
        List<String> parsed = CsvParser.parseLine(inchRow);
        assertEquals(9, parsed.size());
        assertEquals("Pipa PVC 2\"", parsed.get(0));
        assertEquals("899001", parsed.get(1));

        // 3. UnitConverter API 26-30 safe long overload + null/fallback stock breakdown
        assertEquals(4_000_000_000_000L, UnitConverter.calculateUnitHpp(100_000_000_000L, 40));
        assertEquals(10_000L, UnitConverter.calculateSavings(3_500L, 40, 130_000L));
        List<UnitConverter.UnitSpec> specsWithSecondary = Arrays.asList(
                new UnitConverter.UnitSpec("Pcs", 1, 1_000L, true),
                new UnitConverter.UnitSpec("Pack", 10, 9_500L, false),
                new UnitConverter.UnitSpec("Dus", 40, 36_000L, false));
        assertEquals("15 Pcs (1 Pack 5 Pcs)", UnitConverter.formatStockBreakdown(15, "Pcs", specsWithSecondary));

        // 4. PinHasher null safety & RbacGuard fail-closed
        assertFalse(PinHasher.verifyPin(null, "salt", "hash"));
        assertFalse(PinHasher.verifyPin("1234", null, "hash"));
        assertTrue(RbacGuard.allowedTabsForRole("UNKNOWN_ROLE").isEmpty());

        // 5. ReceiptFormatter & KasbonReceiptFormatter: VOID watermark, 58mm price preservation, invalid date -> "-"
        assertEquals("-", ReceiptFormatter.formatReceiptTimestamp("tanggal-rusak", ZoneOffset.UTC));
        assertEquals("-", ReceiptFormatter.formatReceiptTimestamp(null, ZoneOffset.UTC));

        StoreEntity st = new StoreEntity("s-void", "Toko Void");
        st.paperSize = PosConstants.PAPER_SIZE_58MM;
        TransactionEntity voidTrx = new TransactionEntity(
                "t-void", "s-void", "NATA-D1-261125-0009", "u-1",
                "2026-11-25T03:00:00.000Z", 125_000L, 125_000L, 125_000L, PosConstants.PaymentMethod.TUNAI);
        voidTrx.status = PosConstants.TransactionStatus.VOID;
        TransactionItemEntity item = new TransactionItemEntity(
                "i-v1", "t-void", "p-1", "Kopi Bubuk Kemasan Hemat", "Pack",
                10, 1, 125_000L, 100_000L, 0L, 125_000L);
        CheckoutRepository.CheckoutReceipt voidReceipt = new CheckoutRepository.CheckoutReceipt(
                voidTrx, Collections.singletonList(item), st, "Master", null);

        String waVoid = ReceiptFormatter.formatWhatsAppReceipt(voidReceipt);
        assertTrue(waVoid.contains("[STATUS: VOID"));
        String escPosVoid = new String(ReceiptFormatter.buildEscPosBytes(voidReceipt, 58), StandardCharsets.ISO_8859_1);
        assertTrue(escPosVoid.contains("STATUS: VOID"));
        assertTrue("Nominal harga 58mm tidak boleh terpotong!", escPosVoid.contains("125.000"));

        // KasbonReceiptFormatter VOID watermark & latest payment resolution
        KasbonRecordEntity kRec = new KasbonRecordEntity(
                "k-1", "s-void", "t-void", "Pak Budi", 125_000L);
        kRec.status = PosConstants.KasbonStatus.VOID;
        KasbonPaymentEntity olderPay = new KasbonPaymentEntity("kp-1", "k-1", "s-void", 25_000L, PosConstants.PaymentMethod.TUNAI, "u-1");
        olderPay.paidAt = "2026-11-25T04:00:00.000Z";
        KasbonPaymentEntity newerPay = new KasbonPaymentEntity("kp-2", "k-1", "s-void", 50_000L, PosConstants.PaymentMethod.QRIS, "u-1");
        newerPay.paidAt = "2026-11-25T06:00:00.000Z";
        TransactionRepository.KasbonWithDetails kDetail = new TransactionRepository.KasbonWithDetails(
                kRec, voidTrx, Arrays.asList(
                        new TransactionRepository.KasbonPaymentDetail(olderPay, "Kasir A"),
                        new TransactionRepository.KasbonPaymentDetail(newerPay, "Kasir B")));
        String kasbonProof = KasbonReceiptFormatter.formatPaymentProof(st.storeName, kDetail, null, null);
        assertTrue(kasbonProof.contains("[STATUS: VOID"));
        assertTrue("Harus menampilkan pembayaran terbaru berdasarkan paidAt (Rp50.000)!", kasbonProof.contains("Rp50.000"));
        assertTrue(kasbonProof.contains("Kasir B"));

        // KulakanFormatter validasi qty <= 0
        try {
            ProductEntity p = new ProductEntity("p-k", "s-1", "Gula", 10_000L, 12_000L);
            new KulakanFormatter.KulakanOrderEntry(p, 0);
            fail("Kulakan orderQty <= 0 wajib ditolak!");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}
