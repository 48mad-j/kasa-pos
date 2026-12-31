package com.nata.pos.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.data.repository.AuthRepository;
import com.nata.pos.core.data.repository.CheckoutRepository;
import com.nata.pos.core.data.repository.InventoryRepository;
import com.nata.pos.core.data.repository.PosValidationException;
import com.nata.pos.core.data.repository.TransactionRepository;
import com.nata.pos.core.domain.CartItem;
import com.nata.pos.core.domain.UnauthorizedRoleException;
import com.nata.pos.core.service.KasbonReceiptFormatter;
import com.nata.pos.core.service.LocalBackupService;
import com.nata.pos.core.service.ProfitLossReportService;
import com.nata.pos.core.util.TimeProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Tes integrasi menyeluruh Room SQLite + FTS4 + 4 Trigger + Partial Unique Index +
 * seluruh ACID Repository & Service pada runtime Android (Robolectric).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PosDatabaseAndRepositoriesTest {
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
        Context context = ApplicationProvider.getApplicationContext();
        db = PosDatabase.createInMemory(context);
        clock = new AtomicReference<>(Instant.parse("2026-11-25T03:00:00Z"));
        fakeTime = clock::get;

        authRepo = new AuthRepository(db, fakeTime);
        inventoryRepo = new InventoryRepository(db, fakeTime);
        checkoutRepo = new CheckoutRepository(db, fakeTime, ZoneOffset.UTC);
        transactionRepo = new TransactionRepository(db, fakeTime, ZoneOffset.UTC);
        reportService = new ProfitLossReportService(db, ZoneOffset.UTC);
        backupService = new LocalBackupService(db, fakeTime);

        store = authRepo.completeFirstTimeSetup(
                "Toko Jaya Sembako",
                "Pak Budi",
                "1234",
                "Nama ibu kandung?",
                "Siti",
                PosConstants.PlanType.FREE,
                "Kasir Rina",
                "5678");
        master = db.userDao().getActiveForStoreByRole(store.storeId, PosConstants.UserRole.MASTER).get(0);
        kasir = db.userDao().getActiveForStoreByRole(store.storeId, PosConstants.UserRole.KASIR).get(0);
    }

    @After
    public void tearDown() {
        db.close();
    }

    @Test
    public void authPinLockout_locks30SecondsAfter5FailuresAndRecoversOffline() {
        // 4x salah -> masih WRONG_PIN
        for (int i = 1; i <= 4; i++) {
            AuthRepository.PinLoginResult res = authRepo.verifyPinLogin(master.userId, "0000");
            assertFalse(res.success);
            assertEquals(AuthRepository.PinLoginFailureReason.WRONG_PIN, res.failureReason);
            assertEquals(5 - i, res.remainingAttempts);
        }

        // Ke-5 salah -> LOCKED_OUT 30 detik
        AuthRepository.PinLoginResult locked = authRepo.verifyPinLogin(master.userId, "0000");
        assertFalse(locked.success);
        assertEquals(AuthRepository.PinLoginFailureReason.LOCKED_OUT, locked.failureReason);
        assertEquals(30, locked.remainingLockoutSeconds);

        // Meski PIN benar saat masih terkunci, tetap ditolak
        clock.set(clock.get().plusSeconds(10));
        AuthRepository.PinLoginResult stillLocked = authRepo.verifyPinLogin(master.userId, "1234");
        assertFalse(stillLocked.success);
        assertEquals(AuthRepository.PinLoginFailureReason.LOCKED_OUT, stillLocked.failureReason);
        assertEquals(20, stillLocked.remainingLockoutSeconds);

        // Setelah >= 30 detik, PIN benar berhasil & reset percobaan gagal
        clock.set(clock.get().plusSeconds(25));
        AuthRepository.PinLoginResult unlocked = authRepo.verifyPinLogin(master.userId, "1234");
        assertTrue(unlocked.success);
        assertNotNull(unlocked.user);
        assertEquals(0, unlocked.user.failedAttempts);

        // Pemulihan PIN Master offline via jawaban pertanyaan pemulihan
        assertFalse(authRepo.resetMasterPinWithRecovery(store.storeId, "salah", "9999"));
        assertTrue(authRepo.resetMasterPinWithRecovery(store.storeId, "  siti ", "9999"));
        assertTrue(authRepo.verifyPinLogin(master.userId, "9999").success);
    }

    @Test
    public void fts4TriggersAndPartialBarcodeIndex_workOnInsertArchiveRestore() {
        ProductWithUnits indomie = saveSampleIndomie(80);

        // Trigger INSERT mengindeks otomatis ke products_fts
        List<ProductWithUnits> hits = db.productDao().searchProductsWithUnitsFts(store.storeId, "indo", 10);
        assertEquals(1, hits.size());
        assertEquals(indomie.product.productId, hits.get(0).product.productId);
        assertEquals(2, hits.get(0).units.size());

        // Barcode duplikat pada produk aktif wajib ditolak
        try {
            inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                    store.storeId, master.userId, master.role, null,
                    "Mie Lain", "8998866200011", "Mie", "Pcs",
                    2_000L, 3_000L, 10, 5, null, null));
            fail("Harusnya gagal karena barcode duplikat aktif");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("sudah dipakai"));
        }

        // Soft-delete (archive): Trigger UPDATE menghapus dari products_fts & membebaskan barcode!
        inventoryRepo.archiveProduct(store.storeId, indomie.product.productId);
        assertTrue(db.productDao().searchProductsWithUnitsFts(store.storeId, "indo", 10).isEmpty());
        assertNull(db.productDao().findByBarcode(store.storeId, "8998866200011"));

        // Produk baru bisa memakai barcode yang sama karena produk lama sudah arsip (partial unique index)
        ProductWithUnits replacement = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, null,
                "Indomie Jumbo Baru", "8998866200011", "Mie", "Pcs",
                3_200L, 4_000L, 20, 5, null, null));
        assertNotNull(db.productDao().findByBarcode(store.storeId, "8998866200011"));

        // Mencoba restore produk pertama saat replacement masih aktif -> PosValidationException (bukan crash SQLite!)
        try {
            inventoryRepo.restoreProduct(store.storeId, indomie.product.productId);
            fail("Restore produk dengan barcode bentrok aktif wajib melempar PosValidationException");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("sedang dipakai"));
        }

        // Arsipkan replacement, lalu restore produk pertama -> FTS4 otomatis mengindeks ulang!
        inventoryRepo.archiveProduct(store.storeId, replacement.product.productId);
        inventoryRepo.restoreProduct(store.storeId, indomie.product.productId);
        List<ProductWithUnits> afterRestore = db.productDao().searchProductsWithUnitsFts(store.storeId, "indomie goreng", 10);
        assertEquals(1, afterRestore.size());
        assertEquals(indomie.product.productId, afterRestore.get(0).product.productId);
    }

    @Test
    public void checkoutMultiUnit_hppSnapshotImmunity_andMasterOnlyVoidAcid() {
        ProductWithUnits indomie = saveSampleIndomie(80);
        ProductUnitEntity pcs = findUnit(indomie, "Pcs");
        ProductUnitEntity dus = findUnit(indomie, "Dus");

        // Jual 1 Dus (40 Pcs @ Rp130.000, HPP 40*2.800=112.000) + 2 Pcs (@ Rp3.500, HPP 2*2.800=5.600)
        List<CartItem> items = Arrays.asList(
                new CartItem(indomie.product, dus, 1, 2_000L), // line = 128.000
                new CartItem(indomie.product, pcs, 2, 0L));    // line = 7.000
        CheckoutRepository.CheckoutReceipt receipt = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, kasir.userId, kasir.role, items,
                        PosConstants.PaymentMethod.TUNAI, 5_000L, 150_000L,
                        null, null, null));

        // Subtotal = 135.000, Diskon nota = 5.000 -> Total = 130.000, Kembali = 20.000
        assertEquals(135_000L, receipt.transaction.subtotal);
        assertEquals(130_000L, receipt.transaction.totalAmount);
        assertEquals(20_000L, receipt.transaction.changeAmount);

        // Stok terpotong 40 + 2 = 42 -> sisa 38 Pcs
        ProductEntity afterSale = db.productDao().getProductById(indomie.product.productId);
        assertNotNull(afterSale);
        assertEquals(38, afterSale.stockQty);

        // TC-04: Naikkan harga modal/HPP produk di katalog -> laba historis transaksi TIDAK BOLEH BERUBAH!
        inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, indomie.product.productId,
                indomie.product.name, indomie.product.barcode, indomie.product.category, indomie.product.baseUnit,
                3_500L, 4_200L, afterSale.stockQty, 10, null,
                Collections.singletonList(new InventoryRepository.ProductUnitDraft(null, "Dus", 40, 150_000L))));

        CheckoutRepository.TransactionProfitSummary profit =
                checkoutRepo.calculateTransactionProfit(receipt.transaction.trxId);
        // Gross = 130.000 + 7.000 = 137.000, Total Diskon = 2.000 + 5.000 = 7.000,
        // HPP Snapshot = 112.000 + 5.600 = 117.600 -> Laba Bersih = 12.400
        assertEquals(137_000L, profit.grossRevenue);
        assertEquals(7_000L, profit.totalDiscount);
        assertEquals(117_600L, profit.totalHpp);
        assertEquals(12_400L, profit.netProfit);

        // Audit log BR-02 mencatat perubahan harga jual & HPP
        List<StockPriceLogEntity> priceLogs = db.stockLogDao()
                .getRecentByAction(store.storeId, PosConstants.StockActionType.PRICE_UPDATE, 10);
        assertEquals(2, priceLogs.size());

        // TC-07: Kasir DILARANG Void transaksi
        try {
            transactionRepo.voidTransaction(receipt.transaction.trxId, kasir.userId, kasir.role, "Salah input qty");
            fail("Kasir wajib ditolak saat mencoba Void");
        } catch (UnauthorizedRoleException expected) {
            assertTrue(expected.getMessage().contains("KASIR"));
        }

        // Master Void dengan alasan terlalu pendek (< 5 karakter) wajib ditolak
        try {
            transactionRepo.voidTransaction(receipt.transaction.trxId, master.userId, master.role, "err");
            fail("Alasan < 5 karakter wajib ditolak");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("minimal 5"));
        }

        // Master Void sah -> status jadi VOID (tidak hard-delete), stok kembali +42 (38 -> 80)
        TransactionRepository.TransactionDetail voided = transactionRepo.voidTransaction(
                receipt.transaction.trxId, master.userId, master.role, "Pelanggan batal belanja");
        assertEquals(PosConstants.TransactionStatus.VOID, voided.transaction.status);
        assertEquals(80, db.productDao().getProductById(indomie.product.productId).stockQty);

        // Anti-double-void: upaya void kedua wajib ditolak
        try {
            transactionRepo.voidTransaction(receipt.transaction.trxId, master.userId, master.role, "Void ulang");
            fail("Double void wajib ditolak");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("sudah dibatalkan"));
        }

        // Akun kasir yang sudah punya transaksi tidak boleh dihapus permanen (harus dinonaktifkan)
        try {
            authRepo.deleteCashierAccount(master.role, kasir.userId);
            fail("Kasir dengan riwayat transaksi tidak boleh dihapus permanen");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("Nonaktifkan"));
        }
    }

    @Test
    public void invoiceSequence_handlesOverflowPast9999WithoutUniqueCollision() {
        ProductWithUnits indomie = saveSampleIndomie(50);
        ProductUnitEntity pcs = findUnit(indomie, "Pcs");

        // Simulasikan transaksi ke-9999 sudah ada pada hari yang sama
        TransactionEntity seed9999 = new TransactionEntity(
                "seed-9999", store.storeId, "NATA-D1-261125-9999", master.userId,
                clock.get().toString(), 3_500L, 3_500L, 3_500L, PosConstants.PaymentMethod.TUNAI);
        db.transactionDao().insertTransaction(seed9999);

        CheckoutRepository.CheckoutReceipt r10000 = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, master.userId, master.role,
                        Collections.singletonList(new CartItem(indomie.product, pcs, 1, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 5_000L, null, null, null));
        CheckoutRepository.CheckoutReceipt r10001 = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, master.userId, master.role,
                        Collections.singletonList(new CartItem(indomie.product, pcs, 1, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 5_000L, null, null, null));

        assertEquals("NATA-D1-261125-10000", r10000.transaction.invoiceNo);
        assertEquals("NATA-D1-261125-10001", r10001.transaction.invoiceNo);
    }

    @Test
    public void kasbonInstallments_accrualProfitReport_andJsonBackupRestoreAcid() {
        ProductWithUnits indomie = saveSampleIndomie(100);
        ProductUnitEntity pcs = findUnit(indomie, "Pcs");

        // Checkout Kasbon 10 Pcs @ Rp3.500 = Rp35.000 (HPP 28.000 -> Laba Akrual 7.000)
        CheckoutRepository.CheckoutReceipt kasbonReceipt = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, master.userId, master.role,
                        Collections.singletonList(new CartItem(indomie.product, pcs, 10, 0L)),
                        PosConstants.PaymentMethod.KASBON, 0L, 0L,
                        "Bu Tini", "08123456789", "RT 02 RW 05"));
        assertNotNull(kasbonReceipt.kasbon);
        assertEquals(PosConstants.KasbonStatus.BELUM_LUNAS, kasbonReceipt.kasbon.status);
        assertEquals(35_000L, kasbonReceipt.kasbon.totalDebt);

        // Cicil Rp20.000 -> sisa Rp15.000 (masih BELUM_LUNAS)
        TransactionRepository.KasbonWithDetails afterFirst = transactionRepo.recordKasbonPayment(
                store.storeId, kasbonReceipt.kasbon.kasbonId, 20_000L,
                PosConstants.PaymentMethod.TUNAI, master.userId, "Cicilan 1");
        assertEquals(15_000L, afterFirst.getRemainingDebt());
        assertEquals(PosConstants.KasbonStatus.BELUM_LUNAS, afterFirst.record.status);

        // Laporan Laba/Rugi Akrual bulanan: Kasir wajib ditolak
        try {
            reportService.generateMonthlyReport(store.storeId, kasir.role, 2026, 11);
            fail("Kasir wajib ditolak mengakses Laporan Laba/Rugi");
        } catch (UnauthorizedRoleException expected) {
            assertTrue(expected.getMessage().contains("KASIR"));
        }

        // Master melihat Laba Bersih Akrual Rp7.000 & Piutang Belum Tertagih terpisah Rp15.000
        ProfitLossReportService.MonthlyProfitLossReport report =
                reportService.generateMonthlyReport(store.storeId, master.role, 2026, 11);
        assertEquals(35_000L, report.grossRevenue);
        assertEquals(28_000L, report.totalHpp);
        assertEquals(7_000L, report.netProfit);
        assertEquals(15_000L, report.uncollectedReceivables);
        assertEquals(1, report.completedCount);
        assertEquals(4, report.weeklyProfits.size());
        assertEquals(7_000L, report.weeklyProfits.get(3).profit); // Tgl 25 masuk Mgg 4
        assertTrue(ProfitLossReportService.buildSummaryCsv(report).contains("Laba Bersih,7000"));
        assertTrue(ProfitLossReportService.buildTransactionsCsv(report).contains(kasbonReceipt.transaction.invoiceNo));

        // Lunasi sisa Rp15.000 -> otomatis berubah menjadi LUNAS
        TransactionRepository.KasbonWithDetails afterFinal = transactionRepo.recordKasbonPayment(
                store.storeId, kasbonReceipt.kasbon.kasbonId, 15_000L,
                PosConstants.PaymentMethod.QRIS, master.userId, "Pelunasan");
        assertEquals(0L, afterFinal.getRemainingDebt());
        assertEquals(PosConstants.KasbonStatus.LUNAS, afterFinal.record.status);

        String proofWa = KasbonReceiptFormatter.formatPaymentProof(store.storeName, afterFinal, null, null);
        assertTrue(proofWa.contains("STATUS       : LUNAS"));
        assertTrue(KasbonReceiptFormatter.buildEscPosBytes(store, afterFinal, null, 58).length > 40);

        // Backup JSON (Master-only) -> Ubah stok -> Restore ACID dengan konfirmasi PIN Master
        String backupJson = backupService.exportBackupJson(store.storeId, master.role);
        LocalBackupService.BackupValidationSummary summary = backupService.validateBackupJson(backupJson);
        assertEquals(PosDatabase.SCHEMA_VERSION, summary.schemaVersion);
        assertEquals(1, summary.productCount);
        assertEquals(1, summary.transactionCount);

        // Ubah stok lokal menjadi 1 agar terbukti restore benar-benar mengembalikan 90
        db.productDao().updateStock(indomie.product.productId, 1, PosConstants.SyncStatus.SYNCED, clock.get().toString());
        assertEquals(1, db.productDao().getProductById(indomie.product.productId).stockQty);

        // PIN salah wajib gagal
        try {
            backupService.restoreBackupJson(backupJson, master.userId, master.role, "0000");
            fail("Restore dengan PIN salah wajib ditolak");
        } catch (LocalBackupService.BackupException expected) {
            assertTrue(expected.getMessage().contains("PIN Master"));
        }

        // Restore sukses -> stok kembali 90 dan FTS4 tetap otomatis terindeks!
        LocalBackupService.BackupRestoreResult restored =
                backupService.restoreBackupJson(backupJson, master.userId, master.role, "1234");
        assertEquals(store.storeId, restored.store.storeId);
        assertEquals(90, db.productDao().getProductById(indomie.product.productId).stockQty);
        assertEquals(1, db.productDao().searchProductsWithUnitsFts(store.storeId, "indomie", 10).size());
    }

    @Test
    public void checkoutSecurity_validatesDbUnitsCashierStatusRoleAndLocalWibTimezone() {
        ProductWithUnits indomie = saveSampleIndomie(80);
        ProductUnitEntity pcs = findUnit(indomie, "Pcs");

        // 1. Manipulasi harga / konversi di CartItem wajib ditolak
        ProductUnitEntity tamperedPrice = new ProductUnitEntity(
                pcs.unitId, pcs.productId, pcs.unitName, pcs.conversionQty, 100L, true);
        try {
            checkoutRepo.processCheckout(new CheckoutRepository.CheckoutRequest(
                    store.storeId, kasir.userId, kasir.role,
                    Collections.singletonList(new CartItem(indomie.product, tamperedPrice, 1, 0L)),
                    PosConstants.PaymentMethod.TUNAI, 0L, 5_000L, null, null, null));
            fail("Harga CartItem yang tidak cocok dengan product_units DB wajib ditolak");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("diperbarui"));
        }

        // 2. Spoofing role kasir (kasir mengaku MASTER) wajib ditolak
        try {
            checkoutRepo.processCheckout(new CheckoutRepository.CheckoutRequest(
                    store.storeId, kasir.userId, PosConstants.UserRole.MASTER,
                    Collections.singletonList(new CartItem(indomie.product, pcs, 1, 0L)),
                    PosConstants.PaymentMethod.TUNAI, 0L, 5_000L, null, null, null));
            fail("Role kasir yang tidak sesuai DB wajib ditolak");
        } catch (UnauthorizedRoleException expected) {
            assertTrue(expected.getMessage().contains("Role"));
        }

        // 3. Kasir nonaktif wajib ditolak checkout
        authRepo.setCashierActive(master.userId, master.role, store.storeId, kasir.userId, false);
        try {
            checkoutRepo.processCheckout(new CheckoutRepository.CheckoutRequest(
                    store.storeId, kasir.userId, kasir.role,
                    Collections.singletonList(new CartItem(indomie.product, pcs, 1, 0L)),
                    PosConstants.PaymentMethod.TUNAI, 0L, 5_000L, null, null, null));
            fail("Kasir nonaktif wajib ditolak checkout");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("dinonaktifkan"));
        }
        authRepo.setCashierActive(master.userId, master.role, store.storeId, kasir.userId, true);

        // 4. Zona waktu WIB: pukul 2026-11-24T17:30:00Z == 2026-11-25 00:30 WIB -> nomor struk 261125
        ZoneId wib = ZoneId.of("Asia/Jakarta");
        clock.set(Instant.parse("2026-11-24T17:30:00Z"));
        CheckoutRepository wibCheckout = new CheckoutRepository(db, fakeTime, wib);
        TransactionRepository wibTrxRepo = new TransactionRepository(db, fakeTime, wib);

        CheckoutRepository.CheckoutReceipt wibReceipt = wibCheckout.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, kasir.userId, kasir.role,
                        Collections.singletonList(new CartItem(indomie.product, pcs, 1, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 5_000L, null, null, null));
        assertEquals("NATA-D1-261125-0001", wibReceipt.transaction.invoiceNo);
        assertEquals(1, wibTrxRepo.getTransactions(store.storeId, TransactionRepository.HistoryFilter.TODAY).size());
    }

    @Test
    public void kasbonVoidAndDbRbac_allowsUnpaidVoidBlocksPaidVoidAndRejectsSpoofedMaster() {
        ProductWithUnits indomie = saveSampleIndomie(50);
        ProductUnitEntity pcs = findUnit(indomie, "Pcs");

        // Kasbon 1: belum dicicil -> boleh di-VOID oleh Master, stok kembali, kasbon jadi VOID
        CheckoutRepository.CheckoutReceipt k1 = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, kasir.userId, kasir.role,
                        Collections.singletonList(new CartItem(indomie.product, pcs, 5, 0L)),
                        PosConstants.PaymentMethod.KASBON, 0L, 0L, "Pak Joko", null, null));
        assertEquals(45, db.productDao().getProductById(indomie.product.productId).stockQty);

        // Spoofing RBAC: kasir.userId mengirim actorRole = MASTER wajib ditolak berdasar DB
        try {
            transactionRepo.voidTransaction(
                    k1.transaction.trxId, kasir.userId, PosConstants.UserRole.MASTER, "Coba spoof");
            fail("Kasir yang mengirim string role MASTER wajib ditolak verifikasi DB");
        } catch (UnauthorizedRoleException expected) {
            assertTrue(expected.getMessage().contains("KASIR"));
        }

        TransactionRepository.TransactionDetail k1Voided = transactionRepo.voidTransaction(
                k1.transaction.trxId, master.userId, master.role, "Pembeli batal ambil");
        assertEquals(PosConstants.TransactionStatus.VOID, k1Voided.transaction.status);
        assertNotNull(k1Voided.kasbon);
        assertEquals(PosConstants.KasbonStatus.VOID, k1Voided.kasbon.status);
        assertEquals(50, db.productDao().getProductById(indomie.product.productId).stockQty);

        // Kasbon 2: sudah dicicil sebagian -> WAJIB ditolak saat dicoba VOID
        CheckoutRepository.CheckoutReceipt k2 = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, kasir.userId, kasir.role,
                        Collections.singletonList(new CartItem(indomie.product, pcs, 10, 0L)),
                        PosConstants.PaymentMethod.KASBON, 0L, 0L, "Bu Sari", null, null));
        assertNotNull(k2.kasbon);
        TransactionRepository.KasbonWithDetails paidPartial = transactionRepo.recordKasbonPayment(
                store.storeId, k2.kasbon.kasbonId, 10_000L,
                PosConstants.PaymentMethod.TUNAI, kasir.userId, "Cicilan awal");
        assertEquals(25_000L, paidPartial.getRemainingDebt());

        TransactionRepository.KasbonWithDetails singleLookup =
                transactionRepo.getKasbonDetail(store.storeId, k2.kasbon.kasbonId);
        assertNotNull(singleLookup);
        assertEquals(1, singleLookup.payments.size());

        try {
            transactionRepo.voidTransaction(
                    k2.transaction.trxId, master.userId, master.role, "Coba void kasbon dicicil");
            fail("Kasbon yang sudah memiliki cicilan masuk tidak boleh di-VOID langsung");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("cicilan"));
        }
        assertEquals(PosConstants.TransactionStatus.COMPLETED,
                db.transactionDao().getById(k2.transaction.trxId).status);
        assertEquals(40, db.productDao().getProductById(indomie.product.productId).stockQty);
    }

    @Test
    public void inventoryOperations_stockInReturnKulakanAndUnitDuplicateValidation() {
        ProductWithUnits indomie = saveSampleIndomie(20);

        // Stok masuk 2 Dus (+80 Pcs -> 100 Pcs)
        ProductEntity afterIn = inventoryRepo.recordStockIn(
                store.storeId, indomie.product.productId, 2, 40, "Dus",
                kasir.userId, kasir.role, "Kiriman distributor");
        assertEquals(100, afterIn.stockQty);

        // Retur valid 5 Pcs -> 95 Pcs
        ProductEntity afterRetur = inventoryRepo.recordStockReturn(
                store.storeId, indomie.product.productId, 5, 1, "Pcs",
                InventoryRepository.ReturnReason.DAMAGED, kasir.userId, kasir.role, "Kemasan sobek");
        assertEquals(95, afterRetur.stockQty);

        // Retur melebihi stok wajib gagal
        try {
            inventoryRepo.recordStockReturn(
                    store.storeId, indomie.product.productId, 200, 1, "Pcs",
                    InventoryRepository.ReturnReason.EXPIRED, master.userId, master.role, null);
            fail("Retur melebihi stok wajib ditolak");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("melebihi stok"));
        }

        // Bulk restock dari daftar kulakan
        int updated = inventoryRepo.recordBulkRestockFromKulakan(
                store.storeId,
                Collections.singletonList(new InventoryRepository.KulakanRestockItem(indomie.product.productId, 15)),
                master.userId, master.role);
        assertEquals(1, updated);
        assertEquals(110, db.productDao().getProductById(indomie.product.productId).stockQty);

        // Duplikasi nama satuan atau isi konversi wajib ditolak
        try {
            inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                    store.storeId, master.userId, master.role, null,
                    "Kopi Sachet", null, "Minuman", "Pcs",
                    1_000L, 1_500L, 10, 5, null,
                    Arrays.asList(
                            new InventoryRepository.ProductUnitDraft(null, "Renceng", 10, 14_000L),
                            new InventoryRepository.ProductUnitDraft(null, "renceng", 20, 27_000L))));
            fail("Nama satuan duplikat wajib ditolak");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("duplikat"));
        }
    }

    @Test
    public void authAndBackupHardening_lockoutFreshDeviceRestoreLegacyV1AndOfflineOnly() {
        // 1. Setup kedua kali pada DB yang sudah terisi wajib ditolak
        try {
            authRepo.completeFirstTimeSetup(
                    "Toko Kedua", "Owner 2", "1111", "Tanya?", "jawab",
                    PosConstants.PlanType.FREE, null, null);
            fail("Setup kedua tanpa reset wajib ditolak");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("sudah terdaftar"));
        }

        // 2. Lockout pada jawaban pemulihan PIN (5x salah -> terkunci 30 detik)
        for (int i = 0; i < 5; i++) {
            assertFalse(authRepo.resetMasterPinWithRecovery(store.storeId, "tebakan-salah", "9999"));
        }
        try {
            authRepo.resetMasterPinWithRecovery(store.storeId, "siti", "9999");
            fail("Percobaan ke-6 saat terkunci wajib melempar PosValidationException");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("Coba lagi dalam"));
        }
        clock.set(clock.get().plusSeconds(31));
        assertTrue(authRepo.resetMasterPinWithRecovery(store.storeId, "siti", "1234"));

        // 3. Brute-force PIN pada LocalBackupService wajib memicu lockout 30 detik
        ProductWithUnits indomie = saveSampleIndomie(30);
        String backupJson = backupService.exportBackupJson(store.storeId, master.userId, master.role);
        for (int i = 0; i < 5; i++) {
            try {
                backupService.restoreBackupJson(backupJson, master.userId, master.role, "0000");
                fail("PIN salah wajib ditolak");
            } catch (LocalBackupService.BackupException expected) {
                assertTrue(expected.getMessage().contains("PIN Master"));
            }
        }
        try {
            backupService.restoreBackupJson(backupJson, master.userId, master.role, "1234");
            fail("PIN benar saat lockout wajib ditolak");
        } catch (LocalBackupService.BackupException expected) {
            assertTrue(expected.getMessage().contains("terkunci"));
        }
        clock.set(clock.get().plusSeconds(31));

        // 4. Reset lokal + Restore di perangkat baru/kosong (restoreBackupOnFreshDevice)
        backupService.resetLocalStore(master.userId, master.role, "1234");
        assertNull(db.storeDao().getPrimaryStore());

        try {
            backupService.restoreBackupOnFreshDevice(backupJson, "0000");
            fail("Fresh restore dengan PIN backup salah wajib ditolak");
        } catch (LocalBackupService.BackupException expected) {
            assertTrue(expected.getMessage().contains("tidak cocok"));
        }

        LocalBackupService.BackupRestoreResult freshRestored =
                backupService.restoreBackupOnFreshDevice(backupJson, "1234");
        assertEquals(store.storeId, freshRestored.store.storeId);
        assertEquals(1, db.productDao().searchProductsWithUnitsFts(store.storeId, "indomie", 10).size());

        // 5. Restore backup skema lama (v1) tanpa kolom opsional -> normalisasi default tanpa crash NOT NULL
        String legacyV1Json = "{"
                + "\"schema_version\": 1,"
                + "\"exported_at\": \"2026-01-01T00:00:00Z\","
                + "\"tables\": {"
                + "  \"stores\": [{\"storeId\": \"" + store.storeId + "\", \"storeName\": \"Toko Lama\"}],"
                + "  \"users\": [{\"userId\": \"" + master.userId + "\", \"storeId\": \"" + store.storeId
                + "\", \"fullName\": \"Owner Lama\", \"role\": \"MASTER\", \"pinHash\": \"" + master.pinHash
                + "\", \"pinSalt\": \"" + master.pinSalt + "\", \"isActive\": true}],"
                + "  \"products\": [{\"productId\": \"" + indomie.product.productId + "\", \"storeId\": \""
                + store.storeId + "\", \"name\": \"Gula Pasir\", \"costPrice\": 12000, \"sellPrice\": 15000, \"stockQty\": 10}]"
                + "}}";
        LocalBackupService.BackupRestoreResult v1Restored =
                backupService.restoreBackupJson(legacyV1Json, master.userId, master.role, "1234");
        assertEquals("Toko Lama", v1Restored.store.storeName);
        assertEquals("D1", db.storeDao().getById(store.storeId).deviceCode);
        assertEquals(1, db.productDao().searchProductsWithUnitsFts(store.storeId, "gula", 10).size());

        // 6. Mode offline tunggal: setup PRO ditolak, backup lama berlabel PRO dinormalisasi ke FREE,
        //    dan operasi inventory/checkout/kasbon/cicilan tidak menulis ke sync_queue
        backupService.resetLocalStore(master.userId, master.role, "1234");
        try {
            authRepo.completeFirstTimeSetup(
                    "Toko Ditolak", "Bos", "2468", "Kota?", "jogja",
                    "PRO", null, null);
            fail("Paket PRO yang sudah dihapus wajib ditolak saat setup.");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("tidak valid"));
        }

        StoreEntity offlineStore = authRepo.completeFirstTimeSetup(
                "Toko Offline", "Bos Offline", "2468", "Kota?", "jogja",
                PosConstants.PlanType.FREE, "Kasir Offline", "1357");
        UserEntity offlineMaster = db.userDao().getActiveForStoreByRole(offlineStore.storeId, PosConstants.UserRole.MASTER).get(0);
        ProductWithUnits offlineItem = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                offlineStore.storeId, offlineMaster.userId, offlineMaster.role, null,
                "Beras 5kg", null, "Sembako", "Karung",
                55_000L, 65_000L, 20, 3, null, null));
        CheckoutRepository.CheckoutReceipt offlineSale = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        offlineStore.storeId, offlineMaster.userId, offlineMaster.role,
                        Collections.singletonList(new CartItem(offlineItem.product, offlineItem.getBaseUnitEntry(), 1, 0L)),
                        PosConstants.PaymentMethod.KASBON, 0L, 0L, "Pak Ahmad", null, null));
        transactionRepo.recordKasbonPayment(
                offlineStore.storeId, offlineSale.kasbon.kasbonId, 65_000L,
                PosConstants.PaymentMethod.QRIS, offlineMaster.userId, "Lunas");
        assertTrue(db.syncQueueDao().getAllFifo().isEmpty());

        // Backup lama yang pernah menyimpan planType "PRO" + sync_queue tetap dapat di-restore aman sebagai FREE
        String legacyProJson = "{"
                + "\"schema_version\": 3,"
                + "\"tables\": {"
                + "  \"stores\": [{\"storeId\": \"" + offlineStore.storeId
                + "\", \"storeName\": \"Toko Migrasi\", \"planType\": \"PRO\", \"cloudAccountEmail\": \"lama@toko.id\"}],"
                + "  \"users\": [{\"userId\": \"" + offlineMaster.userId + "\", \"storeId\": \"" + offlineStore.storeId
                + "\", \"fullName\": \"Bos Migrasi\", \"role\": \"MASTER\", \"pinHash\": \"" + offlineMaster.pinHash
                + "\", \"pinSalt\": \"" + offlineMaster.pinSalt + "\", \"isActive\": true}],"
                + "  \"sync_queue\": [{\"queueId\": \"q-legacy-1\", \"entityType\": \"stores\", \"entityId\": \""
                + offlineStore.storeId + "\", \"operation\": \"UPSERT\", \"payloadJson\": \"{}\"}]"
                + "}}";
        LocalBackupService.BackupRestoreResult normalizedPro =
                backupService.restoreBackupJson(legacyProJson, offlineMaster.userId, offlineMaster.role, "2468");
        assertEquals("Toko Migrasi", normalizedPro.store.storeName);
        assertEquals(PosConstants.PlanType.FREE, normalizedPro.store.planType);
        assertNull(normalizedPro.store.cloudAccountEmail);
        assertTrue(db.syncQueueDao().getAllFifo().isEmpty());
    }

    @Test
    public void authRepository_atomicCashierUpdateMasterPinChangeStoreSettingsAndOfflineOnly() {
        // 1. Atomisitas updateCashierAccount: PIN tidak valid (3 digit) TIDAK boleh mengubah nama/status di DB!
        try {
            authRepo.updateCashierAccount(
                    master.userId, master.role, store.storeId,
                    kasir.userId, "Kasir Gagal", false, "123");
            fail("PIN 3 digit wajib ditolak sebelum update DB");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("4 digit"));
        }
        UserEntity unchanged = db.userDao().getById(kasir.userId);
        assertNotNull(unchanged);
        assertEquals("Kasir Rina", unchanged.fullName);
        assertTrue(unchanged.isActive);

        // 2. Spoofing RBAC pada updateCashierAccount (kasir mengaku MASTER) wajib ditolak
        try {
            authRepo.updateCashierAccount(
                    kasir.userId, PosConstants.UserRole.MASTER, store.storeId,
                    kasir.userId, "Self Hack", true, "9999");
            fail("Kasir wajib ditolak mengubah akun kasir");
        } catch (UnauthorizedRoleException expected) {
            assertTrue(expected.getMessage().contains("KASIR"));
        }

        // 3. Update kasir valid (nama + nonaktif + PIN baru) dalam 1 transaksi atomik
        UserEntity updatedKasir = authRepo.updateCashierAccount(
                master.userId, master.role, store.storeId,
                kasir.userId, "Kasir Rina Baru", false, "4321");
        assertEquals("Kasir Rina Baru", updatedKasir.fullName);
        assertFalse(updatedKasir.isActive);
        assertFalse(authRepo.verifyPinLogin(kasir.userId, "4321").success); // nonaktif

        authRepo.updateCashierAccount(
                master.userId, master.role, store.storeId,
                kasir.userId, "Kasir Rina Baru", true, null);
        assertFalse(authRepo.verifyPinLogin(kasir.userId, "5678").success); // PIN lama ditolak
        assertTrue(authRepo.verifyPinLogin(kasir.userId, "4321").success);  // PIN baru sukses

        // 4. Ubah PIN Master atomik + kembalikan UserEntity terbaru
        try {
            authRepo.changeMasterPin(master.userId, "0000", "8888");
            fail("PIN lama salah wajib ditolak");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("PIN lama salah"));
        }
        UserEntity refreshedMaster = authRepo.changeMasterPin(master.userId, "1234", "8888");
        assertFalse(authRepo.verifyPinLogin(master.userId, "1234").success);
        assertTrue(authRepo.verifyPinLogin(refreshedMaster.userId, "8888").success);

        // 5. Mode lokal offline: updateStoreProfile, updateReceiptTemplate, updateStoreMediaPath,
        //    updateCashierAccount, dan changeMasterPin tersimpan lokal tanpa mengisi sync_queue
        backupService.resetLocalStore(master.userId, master.role, "8888");
        StoreEntity localStore = authRepo.completeFirstTimeSetup(
                "Toko Lokal", "Owner Lokal", "2468", "Kota?", "bandung",
                PosConstants.PlanType.FREE, "Kasir Lokal", "1357");
        UserEntity localMaster = db.userDao().getActiveForStoreByRole(localStore.storeId, PosConstants.UserRole.MASTER).get(0);
        UserEntity localKasir = db.userDao().getActiveForStoreByRole(localStore.storeId, PosConstants.UserRole.KASIR).get(0);

        StoreEntity s1 = authRepo.updateStoreProfile(
                localMaster.userId, localMaster.role, localStore.storeId,
                "Toko Lokal v2", "Jl. Asia Afrika", "08111", 8, "d2");
        assertEquals("Toko Lokal v2", s1.storeName);
        assertEquals("D2", s1.deviceCode);

        StoreEntity s2 = authRepo.updateReceiptTemplate(
                localMaster.userId, localMaster.role, localStore.storeId,
                PosConstants.PAPER_SIZE_80MM, "HEADER BARU", "FOOTER BARU", true);
        assertEquals(PosConstants.PAPER_SIZE_80MM, s2.paperSize);
        assertEquals("true", db.localSettingDao().getValue(PosConstants.LocalSettingKeys.RECEIPT_SHOW_LOGO));

        StoreEntity s3 = authRepo.updateStoreMediaPath(
                localMaster.userId, localMaster.role, localStore.storeId,
                "/data/local/logo.png", "/data/local/qris.png");
        assertEquals("/data/local/logo.png", s3.logoPath);
        assertEquals("/data/local/qris.png", s3.qrisImagePath);

        authRepo.updateCashierAccount(
                localMaster.userId, localMaster.role, localStore.storeId,
                localKasir.userId, "Kasir Lokal 2", true, "9753");
        authRepo.changeMasterPin(localMaster.userId, "2468", "8642");

        assertTrue(db.syncQueueDao().getAllFifo().isEmpty());
    }

    @Test
    public void singleUserSetup_appLockToggle_andBiometricUnlock() {
        backupService.resetLocalStore(master.userId, master.role, "1234");

        StoreEntity singleStore = authRepo.completeSingleUserSetup(
                "Warung Tunggal",
                "Bu Sari",
                "4321",
                "Nama hewan peliharaan?",
                "Kiko",
                true,
                true);
        assertEquals(PosConstants.PlanType.FREE, singleStore.planType);

        List<UserEntity> users = db.userDao().getAllForStore(singleStore.storeId);
        assertEquals(1, users.size());
        assertEquals(PosConstants.UserRole.MASTER, users.get(0).role);
        assertTrue(authRepo.isAppLockEnabled());
        assertTrue(authRepo.isBiometricEnabled());

        // Simulasikan gagal PIN 2x lalu buka pakai sidik jari -> failedAttempts kembali 0
        UserEntity owner = authRepo.getSingleOwnerAccount(singleStore.storeId);
        assertNotNull(owner);
        authRepo.verifyPinLogin(owner.userId, "0000");
        authRepo.verifyPinLogin(owner.userId, "0000");
        AuthRepository.PinLoginResult bioRes = authRepo.unlockWithBiometric(singleStore.storeId);
        assertTrue(bioRes.success);
        assertNotNull(bioRes.user);
        assertEquals(0, bioRes.user.failedAttempts);

        // Mematikan kunci layar juga mematikan biometrik; menyalakan biometrik mengaktifkan kunci lagi
        authRepo.setAppLockEnabled(false);
        assertFalse(authRepo.isAppLockEnabled());
        assertFalse(authRepo.isBiometricEnabled());

        authRepo.setBiometricEnabled(true);
        assertTrue(authRepo.isAppLockEnabled());
        assertTrue(authRepo.isBiometricEnabled());
    }

    @Test
    public void migrationV3ToV4_preservesExistingDataAddsNullablePhotoPathAndKeepsFts4Working() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String dbName = "kasa_migration_v3_v4_test.db";
        context.deleteDatabase(dbName);
        File dbFile = context.getDatabasePath(dbName);
        if (dbFile.getParentFile() != null && !dbFile.getParentFile().exists()) {
            //noinspection ResultOfMethodCallIgnored
            dbFile.getParentFile().mkdirs();
        }

        // Bangun DB SQLite versi 3 persis mengikuti schema export 3.json
        File schema3 = new File("schemas/com.nata.pos.core.data.local.PosDatabase/3.json");
        assertTrue("File schema 3.json wajib tersedia di pos-core/schemas", schema3.isFile());
        String rawSchema = new String(Files.readAllBytes(schema3.toPath()), StandardCharsets.UTF_8);
        JsonObject dbObj = JsonParser.parseString(rawSchema).getAsJsonObject().getAsJsonObject("database");

        try (SQLiteDatabase legacyDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)) {
            JsonArray entities = dbObj.getAsJsonArray("entities");
            for (JsonElement el : entities) {
                JsonObject entity = el.getAsJsonObject();
                String tableName = entity.get("tableName").getAsString();
                String createSql = entity.get("createSql").getAsString().replace("${TABLE_NAME}", tableName);
                legacyDb.execSQL(createSql);
                if (entity.has("indices")) {
                    for (JsonElement idxEl : entity.getAsJsonArray("indices")) {
                        String idxSql = idxEl.getAsJsonObject().get("createSql").getAsString()
                                .replace("${TABLE_NAME}", tableName);
                        legacyDb.execSQL(idxSql);
                    }
                }
            }
            for (JsonElement setupEl : dbObj.getAsJsonArray("setupQueries")) {
                legacyDb.execSQL(setupEl.getAsString());
            }

            // Simulasikan kondisi perangkat nyata v3: partial unique index & FTS4 sudah terpasang lewat Callback.onCreate/onOpen
            legacyDb.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_products_barcode_active "
                            + "ON products(store_id, barcode) "
                            + "WHERE barcode IS NOT NULL AND is_archived = 0;");
            legacyDb.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS products_fts USING fts4("
                            + "product_id, name, barcode, category, notindexed=product_id, tokenize=unicode61);");

            // Isi data riil v3 (tanpa kolom photo_path)
            legacyDb.execSQL(
                    "INSERT INTO stores VALUES('s1','Warung Maju','Jl. Melati','0812',NULL,NULL,'FREE',NULL,'WARUNG MAJU','Terima kasih',58,5,'D1','2026-01-01T00:00:00Z')");
            legacyDb.execSQL(
                    "INSERT INTO users VALUES('u1','s1','Pemilik','MASTER','hash','salt',1,0,NULL,NULL,NULL,'2026-01-01T00:00:00Z')");
            legacyDb.execSQL(
                    "INSERT INTO products VALUES('p1','s1','8991002101012','Minyak Goreng 1L','Sembako','Botol',15500,18000,24,6,NULL,0,NULL,'SYNCED','2026-01-01T00:00:00Z')");
            legacyDb.execSQL(
                    "INSERT INTO product_units(unit_id,product_id,unit_name,conversion_qty,unit_price,is_base,updated_at) "
                            + "VALUES('pu1','p1','Botol',1,18000,1,'2026-01-01T00:00:00Z')");
            legacyDb.setVersion(3);
        }

        // Buka via Room v4 dengan PosDatabase.MIGRATION_3_4
        PosDatabase migrated = PosDatabase.openForTest(context, dbName);
        try {
            ProductEntity loaded = migrated.productDao().getProductById("p1");
            assertNotNull("Produk lama v3 wajib selamat setelah migrasi v4", loaded);
            assertEquals("Minyak Goreng 1L", loaded.name);
            assertEquals(24, loaded.stockQty);
            assertNull("Produk lama v3 wajib memiliki photo_path = null", loaded.photoPath);

            // Pastikan partial unique index idx_products_barcode_active kembali aktif pasca migrasi
            boolean hasPartialIndex = false;
            try (android.database.Cursor idxCursor = migrated.getOpenHelper().getReadableDatabase()
                    .query("PRAGMA index_list('products')")) {
                int nameCol = idxCursor.getColumnIndex("name");
                while (idxCursor.moveToNext()) {
                    if (nameCol >= 0 && "idx_products_barcode_active".equals(idxCursor.getString(nameCol))) {
                        hasPartialIndex = true;
                        break;
                    }
                }
            }
            assertTrue("Partial unique index idx_products_barcode_active wajib dibuat ulang oleh Callback.onOpen()",
                    hasPartialIndex);

            // FTS4 wajib langsung berfungsi pada data lama hasil migrasi
            List<ProductWithUnits> hits = migrated.productDao().searchProductsWithUnitsFts("s1", "minyak", 10);
            assertEquals(1, hits.size());
            assertEquals("p1", hits.get(0).product.productId);

            // Tambah & hapus foto pada produk hasil migrasi
            InventoryRepository migratedInv = new InventoryRepository(migrated, fakeTime);
            migratedInv.saveProduct(new InventoryRepository.SaveProductInput(
                    "s1", "u1", PosConstants.UserRole.MASTER, "p1",
                    loaded.name, loaded.barcode, loaded.category, loaded.baseUnit,
                    loaded.costPrice, loaded.sellPrice, loaded.stockQty, loaded.minStock,
                    loaded.expiredDate, null, "/data/local/product_media/minyak.jpg"));
            assertEquals("/data/local/product_media/minyak.jpg",
                    migrated.productDao().getProductById("p1").photoPath);

            // Barcode duplikat aktif tetap ditolak pasca migrasi berkat idx_products_barcode_active
            try {
                migratedInv.saveProduct(new InventoryRepository.SaveProductInput(
                        "s1", "u1", PosConstants.UserRole.MASTER, null,
                        "Minyak Lain", "8991002101012", "Sembako", "Botol",
                        15_000L, 18_000L, 10, 2, null, null));
                fail("Barcode aktif duplikat pasca migrasi v3->v4 wajib ditolak");
            } catch (PosValidationException expected) {
                assertTrue(expected.getMessage().contains("sudah dipakai"));
            }
        } finally {
            migrated.close();
            context.deleteDatabase(dbName);
        }
    }

    @Test
    public void productPhoto_saveUpdatePreserveAndBackupRestoreV3AndV4Compatibility() {
        // Simpan produk dengan foto opsional
        ProductWithUnits withPhoto = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, null,
                "Es Kopi Susu", null, "Minuman", "Gelas",
                9_000L, 18_000L, 30, 5, null, null, "/files/product_media/kopi.jpg"));
        assertEquals("/files/product_media/kopi.jpg",
                db.productDao().getProductById(withPhoto.product.productId).photoPath);

        // Edit produk via konstruktor legacy 14-arg wajib mempertahankan foto yang sudah ada
        inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, withPhoto.product.productId,
                "Es Kopi Susu Gula Aren", null, "Minuman", "Gelas",
                9_500L, 19_000L, 30, 5, null, null));
        assertEquals("/files/product_media/kopi.jpg",
                db.productDao().getProductById(withPhoto.product.productId).photoPath);

        // Ekspor backup v4 wajib mempertahankan photoPath saat restore
        String backupV4 = backupService.exportBackupJson(store.storeId, master.userId, master.role);
        assertTrue(backupV4.contains("/files/product_media/kopi.jpg"));

        // Hapus foto secara eksplisit (15-arg dengan null)
        inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, withPhoto.product.productId,
                "Es Kopi Susu Gula Aren", null, "Minuman", "Gelas",
                9_500L, 19_000L, 30, 5, null, null, null));
        assertNull(db.productDao().getProductById(withPhoto.product.productId).photoPath);

        // Restore backup v4 mengembalikan photoPath semula
        backupService.restoreBackupJson(backupV4, master.userId, master.role, "1234");
        assertEquals("/files/product_media/kopi.jpg",
                db.productDao().getProductById(withPhoto.product.productId).photoPath);

        // Restore backup lama v3 (tanpa field photoPath) wajib berhasil dengan photoPath = null
        String legacyV3Json = "{"
                + "\"schema_version\": 3,"
                + "\"exported_at\": \"2026-02-01T00:00:00Z\","
                + "\"tables\": {"
                + "  \"stores\": [{\"storeId\": \"" + store.storeId + "\", \"storeName\": \"Toko v3\"}],"
                + "  \"users\": [{\"userId\": \"" + master.userId + "\", \"storeId\": \"" + store.storeId
                + "\", \"fullName\": \"Owner v3\", \"role\": \"MASTER\", \"pinHash\": \"" + master.pinHash
                + "\", \"pinSalt\": \"" + master.pinSalt + "\", \"isActive\": true}],"
                + "  \"products\": [{\"productId\": \"p-v3\", \"storeId\": \""
                + store.storeId + "\", \"name\": \"Gula Pasir 1 kg\", \"category\": \"Sembako\", \"baseUnit\": \"Kg\", \"costPrice\": 15000, \"sellPrice\": 17500, \"stockQty\": 12}]"
                + "}}";
        backupService.restoreBackupJson(legacyV3Json, master.userId, master.role, "1234");
        ProductEntity restoredV3 = db.productDao().getProductById("p-v3");
        assertNotNull(restoredV3);
        assertNull(restoredV3.photoPath);
    }

    @Test
    public void kasaRebrandScenarios_multiUnitRetailAndWholesaleTotalsAndStockLimits() {
        ProductWithUnits indomie = saveSampleIndomie(80);
        ProductWithUnits minyak = inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId, master.userId, master.role, null,
                "Minyak Goreng 1L", "8991002101012", "Sembako", "Botol",
                15_500L, 18_000L, 24, 6, null,
                Collections.singletonList(new InventoryRepository.ProductUnitDraft(null, "Dus", 12, 205_000L))));
        ProductUnitEntity indomiePcs = findUnit(indomie, "Pcs");
        ProductUnitEntity indomieDus = findUnit(indomie, "Dus");
        ProductUnitEntity minyakBotol = findUnit(minyak, "Botol");

        // Skenario Mockup 05 & 07: 1 dus Indomie (Rp130.000) + 1 botol Minyak (Rp18.000) = Rp148.000
        CheckoutRepository.CheckoutReceipt s1 = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, master.userId, master.role,
                        Arrays.asList(
                                new CartItem(indomie.product, indomieDus, 1, 0L),
                                new CartItem(minyak.product, minyakBotol, 1, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 150_000L, null, null, null));
        assertEquals(148_000L, s1.transaction.totalAmount);
        assertEquals(40, db.productDao().getProductById(indomie.product.productId).stockQty);
        assertEquals(23, db.productDao().getProductById(minyak.product.productId).stockQty);

        // Kembalikan stok Indomie ke 80 untuk skenario Mockup 09 & 10
        inventoryRepo.recordStockIn(store.storeId, indomie.product.productId, 40, 1, "Pcs",
                master.userId, master.role, "Restock uji");
        assertEquals(80, db.productDao().getProductById(indomie.product.productId).stockQty);

        // Skenario Mockup 09: 1 dus Indomie (Rp130.000) + 2 botol Minyak (2 x Rp18.000) = Rp166.000
        CheckoutRepository.CheckoutReceipt s2 = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, master.userId, master.role,
                        Arrays.asList(
                                new CartItem(indomie.product, indomieDus, 1, 0L),
                                new CartItem(minyak.product, minyakBotol, 2, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 170_000L, null, null, null));
        assertEquals(166_000L, s2.transaction.totalAmount);

        // Kembalikan stok Indomie ke 80 untuk skenario gabungan Dus + Bungkus & proteksi batas stok
        inventoryRepo.recordStockIn(store.storeId, indomie.product.productId, 40, 1, "Pcs",
                master.userId, master.role, "Restock uji 2");

        // 2 dus (80) + 1 bungkus (1) = 81 > stok 80 -> wajib ditolak!
        try {
            checkoutRepo.processCheckout(new CheckoutRepository.CheckoutRequest(
                    store.storeId, master.userId, master.role,
                    Arrays.asList(
                            new CartItem(indomie.product, indomieDus, 2, 0L),
                            new CartItem(indomie.product, indomiePcs, 1, 0L)),
                    PosConstants.PaymentMethod.TUNAI, 0L, 300_000L, null, null, null));
            fail("Pembelian 2 dus + 1 pcs (81) melebihi stok 80 wajib ditolak");
        } catch (PosValidationException expected) {
            assertTrue(expected.getMessage().contains("tidak mencukupi"));
        }

        // 1 dus (40) + 1 bungkus (1) = Rp133.500 -> sukses, stok 80 menjadi 39
        CheckoutRepository.CheckoutReceipt s3 = checkoutRepo.processCheckout(
                new CheckoutRepository.CheckoutRequest(
                        store.storeId, master.userId, master.role,
                        Arrays.asList(
                                new CartItem(indomie.product, indomieDus, 1, 0L),
                                new CartItem(indomie.product, indomiePcs, 1, 0L)),
                        PosConstants.PaymentMethod.TUNAI, 0L, 150_000L, null, null, null));
        assertEquals(133_500L, s3.transaction.totalAmount);
        assertEquals(39, db.productDao().getProductById(indomie.product.productId).stockQty);
    }

    private ProductWithUnits saveSampleIndomie(int stockQty) {
        return inventoryRepo.saveProduct(new InventoryRepository.SaveProductInput(
                store.storeId,
                master.userId,
                master.role,
                null,
                "Indomie Goreng Original",
                "8998866200011",
                "Mie Instan",
                "Pcs",
                2_800L,
                3_500L,
                stockQty,
                10,
                null,
                Collections.singletonList(
                        new InventoryRepository.ProductUnitDraft(null, "Dus", 40, 130_000L))));
    }

    private ProductUnitEntity findUnit(ProductWithUnits product, String unitName) {
        for (ProductUnitEntity u : product.units) {
            if (unitName.equals(u.unitName)) return u;
        }
        throw new AssertionError("Satuan tidak ditemukan: " + unitName);
    }
}
