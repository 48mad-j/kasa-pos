package com.nata.pos.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.dao.ProductDao;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.data.repository.CheckoutRepository;
import com.nata.pos.core.domain.AppTab;
import com.nata.pos.core.domain.BarcodeDebouncer;
import com.nata.pos.core.domain.CartManager;
import com.nata.pos.core.domain.CartMutationResult;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.domain.UnauthorizedRoleException;
import com.nata.pos.core.service.KulakanFormatter;
import com.nata.pos.core.service.ProfitLossReportService;
import com.nata.pos.core.service.ReceiptFormatter;
import com.nata.pos.core.util.ChunkedQuery;
import com.nata.pos.core.util.CsvParser;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.PinHasher;
import com.nata.pos.core.util.TimeProvider;
import com.nata.pos.core.util.UnitConverter;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Unit test murni JVM untuk seluruh aturan domain, utilitas finansial (64-bit long),
 * RBAC 2 Role, Barcode Debouncer, Keranjang Multi-Satuan, ChunkedQuery, dan Formatter.
 */
public class DomainAndUtilsTest {

    @Test
    public void currencyFormatter_handlesRupiahAndLarge64BitValues() {
        assertEquals("Rp0", CurrencyFormatter.formatRupiah(0L));
        assertEquals("Rp15.000", CurrencyFormatter.formatRupiah(15_000L));
        assertEquals("-Rp50.000", CurrencyFormatter.formatRupiah(-50_000L));
        assertEquals("+Rp25.500", CurrencyFormatter.formatRupiah(25_500L, true, true));
        assertEquals("Rp12.500.000.000", CurrencyFormatter.formatRupiah(12_500_000_000L));
        assertEquals(Long.valueOf(15_000L), CurrencyFormatter.parseRupiah("Rp 15.000"));
        assertEquals(Long.valueOf(-2500L), CurrencyFormatter.parseRupiah("-Rp2.500"));
        assertNull(CurrencyFormatter.parseRupiah("abc"));

        Instant date = Instant.parse("2026-11-25T03:05:00Z");
        assertEquals("NATA-D1-261125-0001", CurrencyFormatter.generateInvoiceNo("d1", date, 1));
        assertEquals("NATA-D1-261125-9999", CurrencyFormatter.generateInvoiceNo("D1", date, 9999));
        assertEquals("NATA-D1-261125-10000", CurrencyFormatter.generateInvoiceNo("D1", date, 10000));

        // 2026-11-24 17:30 UTC == 2026-11-25 00:30 WIB (Asia/Jakarta)
        Instant midnightWib = Instant.parse("2026-11-24T17:30:00Z");
        assertEquals("NATA-D1-261124-0001",
                CurrencyFormatter.generateInvoiceNo("D1", midnightWib, ZoneOffset.UTC, 1));
        assertEquals("NATA-D1-261125-0001",
                CurrencyFormatter.generateInvoiceNo("D1", midnightWib, ZoneId.of("Asia/Jakarta"), 1));
    }

    @Test
    public void unitConverter_exactIntegerConversionsAndBreakdown() {
        assertEquals(24, UnitConverter.toBaseUnits(2, 12));
        assertEquals(2, UnitConverter.maxSellableUnits(29, 12));
        assertEquals(336_000L, UnitConverter.calculateUnitHpp(28_000L, 12));
        assertEquals(10_000L, UnitConverter.calculateSavings(3_500L, 40, 130_000L));
        assertEquals(125_000L, UnitConverter.calculateLineSubtotal(1, 130_000L, 5_000L));

        List<UnitConverter.UnitSpec> specs = Arrays.asList(
                new UnitConverter.UnitSpec("Botol", 1, 30_000L, true),
                new UnitConverter.UnitSpec("Dus", 12, 348_000L, false));
        assertEquals("29 Botol (2 Dus 5 Botol)", UnitConverter.formatStockBreakdown(29, "Botol", specs));

        // Format barang curah kelipatan 1/4 kg (menghindari "400 1/4 kg")
        assertTrue(UnitConverter.isBulkQuarterBaseUnit("1/4 kg"));
        assertTrue(UnitConverter.isBulkQuarterBaseUnit("1/4 Kg"));
        assertFalse(UnitConverter.isBulkQuarterBaseUnit("Kg"));
        assertEquals("0 kg", UnitConverter.formatQuarterKgWeight(0));
        assertEquals("1/4 kg", UnitConverter.formatQuarterKgWeight(1));
        assertEquals("1/2 kg", UnitConverter.formatQuarterKgWeight(2));
        assertEquals("3/4 kg", UnitConverter.formatQuarterKgWeight(3));
        assertEquals("1 kg", UnitConverter.formatQuarterKgWeight(4));
        assertEquals("100 kg", UnitConverter.formatQuarterKgWeight(400));
        assertEquals("100,25 kg", UnitConverter.formatQuarterKgWeight(401));
        assertEquals("100,5 kg", UnitConverter.formatQuarterKgWeight(402));
        assertEquals("100,75 kg", UnitConverter.formatQuarterKgWeight(403));

        List<UnitConverter.UnitSpec> bulkSpecs = Arrays.asList(
                new UnitConverter.UnitSpec("1/4 kg", 1, 6_500L, true),
                new UnitConverter.UnitSpec("1/2 kg", 2, 12_500L, false),
                new UnitConverter.UnitSpec("Kg", 4, 25_000L, false));
        assertTrue(UnitConverter.isBulkQuarterKg("1/4 kg", bulkSpecs));
        assertEquals("100 kg", UnitConverter.formatStockBreakdown(400, "1/4 kg", bulkSpecs));
        assertEquals("10,5 kg", UnitConverter.formatStockBreakdown(42, "1/4 kg", bulkSpecs));

        ProductEntity gula = new ProductEntity("p-gula", "s-1", "Gula Pasir", 5_000L, 6_500L);
        gula.baseUnit = "1/4 kg";
        gula.stockQty = 400;
        gula.minStock = 8;
        ProductWithUnits gulaPw = new ProductWithUnits(gula, Arrays.asList(
                new ProductUnitEntity("u-q", "p-gula", "1/4 kg", 1, 6_500L, true),
                new ProductUnitEntity("u-h", "p-gula", "1/2 kg", 2, 12_500L, false),
                new ProductUnitEntity("u-k", "p-gula", "Kg", 4, 25_000L, false)));
        assertTrue(gulaPw.isBulkQuarterKg());
        assertEquals("100 kg", gulaPw.getFormattedStockCompact());
        assertEquals("100 kg", gulaPw.getFormattedStockBreakdown());
        assertEquals("2 kg", gulaPw.getFormattedMinStock());
        assertEquals(25_000L, gulaPw.findUnitByConversion(4).unitPrice);
    }

    @Test
    public void pinHasher_saltedSha256ConstantTimeVerification() {
        String saltA = PinHasher.generateSalt();
        String saltB = PinHasher.generateSalt();
        assertEquals(32, saltA.length());
        assertNotEquals(saltA, saltB);

        String hashA = PinHasher.hashPin("1234", saltA);
        String hashB = PinHasher.hashPin("1234", saltB);
        assertEquals(64, hashA.length());
        assertNotEquals(hashA, hashB);

        assertTrue(PinHasher.verifyPin("1234", saltA, hashA));
        assertFalse(PinHasher.verifyPin("4321", saltA, hashA));
        assertFalse(PinHasher.verifyPin("1234", saltB, hashA));
    }

    @Test
    public void rbacGuard_enforcesTwoRolesStrictly() {
        assertEquals(4, RbacGuard.allowedTabsForRole(PosConstants.UserRole.MASTER).size());
        assertEquals(3, RbacGuard.allowedTabsForRole(PosConstants.UserRole.KASIR).size());
        assertTrue(RbacGuard.canAccessTab(PosConstants.UserRole.MASTER, AppTab.PROFIL));
        assertFalse(RbacGuard.canAccessTab(PosConstants.UserRole.KASIR, AppTab.PROFIL));
        assertTrue(RbacGuard.canVoidTransaction(PosConstants.UserRole.MASTER));
        assertFalse(RbacGuard.canVoidTransaction(PosConstants.UserRole.KASIR));

        RbacGuard.assertMasterAccess(PosConstants.UserRole.MASTER, "test");
        try {
            RbacGuard.assertMasterAccess(PosConstants.UserRole.KASIR, "Void transaksi");
            fail("Harusnya melempar UnauthorizedRoleException untuk role KASIR");
        } catch (UnauthorizedRoleException expected) {
            assertTrue(expected.getMessage().contains("KASIR"));
        }
    }

    @Test
    public void barcodeDebouncer_blocksDuplicateWithinTwoSecondsOnly() {
        AtomicReference<Instant> clock = new AtomicReference<>(Instant.parse("2026-11-25T10:00:00Z"));
        TimeProvider fakeTime = clock::get;
        BarcodeDebouncer debouncer = new BarcodeDebouncer(2000L, fakeTime);

        assertTrue(debouncer.shouldAccept("8998866200011"));
        clock.set(clock.get().plusMillis(1500));
        assertFalse("Barcode sama dalam < 2 detik wajib ditolak", debouncer.shouldAccept("8998866200011"));

        // Barcode berbeda harus diterima langsung tanpa jeda (0 ms)
        assertTrue(debouncer.shouldAccept("8999999000022"));

        // Kembali ke barcode pertama langsung diterima karena bukan duplikat beruntun
        assertTrue(debouncer.shouldAccept("8998866200011"));

        // Barcode sama tepat setelah >= 2000ms diterima lagi
        clock.set(clock.get().plusMillis(2000));
        assertTrue(debouncer.shouldAccept("8998866200011"));

        // Lompatan jam perangkat mundur (NTP sync) tidak boleh memblokir permanen
        clock.set(clock.get().minusSeconds(5));
        assertTrue(debouncer.shouldAccept("8998866200011"));
    }

    @Test
    public void cartManager_validatesCrossUnitStockAndDiscounts() {
        ProductEntity mie = new ProductEntity("p-1", "s-1", "Indomie Goreng", 2_800L, 3_500L);
        mie.baseUnit = "Pcs";
        mie.stockQty = 45;

        ProductUnitEntity pcs = new ProductUnitEntity("u-pcs", "p-1", "Pcs", 1, 3_500L, true);
        ProductUnitEntity dus = new ProductUnitEntity("u-dus", "p-1", "Dus", 40, 130_000L, false);

        CartManager cart = new CartManager();
        assertTrue(cart.addItem(mie, dus, 1).success); // 40 pcs terpakai
        assertTrue(cart.addItem(mie, pcs, 5).success); // +5 = 45 pcs pas
        CartMutationResult overflow = cart.addItem(mie, pcs, 1); // 46 > 45 -> gagal!
        assertFalse(overflow.success);
        assertTrue(overflow.errorMessage != null && overflow.errorMessage.contains("tidak mencukupi"));

        assertEquals(147_500L, cart.getState().getSubtotal());
        assertTrue(cart.setItemDiscount("p-1::u-dus", 2_500L).success);
        assertTrue(cart.setOrderDiscount(5_000L).success);
        assertEquals(145_000L, cart.getState().getSubtotal());
        assertEquals(140_000L, cart.getState().getTotalAmount());

        CartMutationResult badOrderDisc = cart.setOrderDiscount(200_000L);
        assertFalse(badOrderDisc.success);

        // Satuan produk lain harus ditolak
        ProductUnitEntity foreignUnit = new ProductUnitEntity("u-other", "p-999", "Pcs", 1, 3_500L, true);
        assertFalse(cart.addItem(mie, foreignUnit, 1).success);

        // updateItemQty men-clamp diskon jika qty turun, dan menghapus jika qty <= 0
        assertTrue(cart.updateItemQty("p-1::u-pcs", 2).success);
        assertEquals(42, cart.getState().baseUnitsInCartForProduct("p-1"));
        assertTrue(cart.updateItemQty("p-1::u-pcs", 0).success);
        assertEquals(1, cart.getState().items.size());
        cart.removeItem("p-1::u-dus");
        assertTrue(cart.getState().isEmpty());
        assertEquals(0L, cart.getState().orderDiscount);
    }

    @Test
    public void chunkedQuery_splitsLargeListsSafelyUnderSqliteLimit() {
        List<Integer> input = new ArrayList<>(1250);
        for (int i = 0; i < 1250; i++) input.add(i);

        List<Integer> chunkSizes = new ArrayList<>();
        List<Integer> output = ChunkedQuery.fetchInChunks(input, chunk -> {
            chunkSizes.add(chunk.size());
            return chunk;
        }, 500);

        assertEquals(Arrays.asList(500, 500, 250), chunkSizes);
        assertEquals(1250, output.size());
        assertEquals(Integer.valueOf(0), output.get(0));
        assertEquals(Integer.valueOf(1249), output.get(1249));
    }

    @Test
    public void ftsQuerySanitizer_buildsSafePrefixTokens() {
        assertEquals("", ProductDao.buildFtsMatchQuery("   "));
        assertEquals("beras* 5kg*", ProductDao.buildFtsMatchQuery("Beras 5kg"));
        assertEquals("gas* or* 1* 1* 3kg*", ProductDao.buildFtsMatchQuery("gas' OR 1=1 -- 3kg*"));
    }

    @Test
    public void receiptAndKulakanFormatters_produceExpectedOutputAndEscPos() {
        StoreEntity store = new StoreEntity("s-1", "Toko Ayuk");
        store.receiptHeader = "TOKO AYUK - Sembako";
        store.address = "Jl. Merdeka No. 12";
        store.paperSize = PosConstants.PAPER_SIZE_58MM;

        TransactionEntity trx = new TransactionEntity(
                "t-1", "s-1", "NATA-D1-261125-0001", "u-1",
                "2026-11-25T03:05:00Z", 68_000L, 68_000L, 100_000L, PosConstants.PaymentMethod.TUNAI);
        trx.changeAmount = 32_000L;

        TransactionItemEntity item = new TransactionItemEntity(
                "i-1", "t-1", "p-1", "Beras Pandan 5kg", "Karung",
                1, 1, 68_000L, 60_000L, 0L, 68_000L);

        CheckoutRepository.CheckoutReceipt receipt = new CheckoutRepository.CheckoutReceipt(
                trx, Collections.singletonList(item), store, "Siti Rahayu", null);

        String wa = ReceiptFormatter.formatWhatsAppReceipt(receipt);
        assertTrue(wa.contains("*TOKO AYUK - Sembako*"));
        assertTrue(wa.contains("NATA-D1-261125-0001"));
        assertTrue(wa.contains("Beras Pandan 5kg (1 Karung)  Rp68.000"));
        assertTrue(wa.contains("*TOTAL    : Rp68.000*"));
        assertTrue(wa.contains("Kembali Rp32.000"));

        byte[] escPos = ReceiptFormatter.buildEscPosBytes(receipt, null);
        assertTrue(escPos.length > 50);
        // Header ESC @ (0x1B 0x40) dan Footer Partial Cut (0x1D 0x56 0x42 0x00)
        assertEquals(0x1B, escPos[0]);
        assertEquals(0x40, escPos[1]);
        assertEquals(0x1D, escPos[escPos.length - 4]);
        assertEquals(0x56, escPos[escPos.length - 3]);
        String asText = new String(escPos, StandardCharsets.ISO_8859_1);
        assertTrue(asText.contains("NATA-D1-261125-0001"));

        ProductEntity minyak = new ProductEntity("p-2", "s-1", "Minyak Goreng 2L", 28_000L, 32_000L);
        minyak.baseUnit = "Botol";
        String kulakan = KulakanFormatter.formatSupplierOrder(
                "Toko Ayuk",
                Collections.singletonList(new KulakanFormatter.KulakanOrderEntry(minyak, 10)),
                LocalDate.of(2026, 11, 25));
        assertTrue(kulakan.contains("*DAFTAR PESANAN KULAKAN — TOKO AYUK*"));
        assertTrue(kulakan.contains("25 November 2026"));
        assertTrue(kulakan.contains("Total Estimasi Modal: Rp280.000"));

        assertEquals("25 Nov 2026 03:05",
                ReceiptFormatter.formatReceiptTimestamp("2026-11-25T03:05:00Z", ZoneOffset.UTC));
    }

    @Test
    public void whatsAppReceipt_withItemAndOrderDiscount_maintainsExactArithmetic() {
        StoreEntity store = new StoreEntity("s-1", "Toko Makmur");
        // Item: 1 Dus Rp130.000 - diskon item Rp2.000 = lineSubtotal Rp128.000
        // Order discount Rp5.000 -> trx.subtotal = 128.000, trx.totalAmount = 123.000
        TransactionEntity trx = new TransactionEntity(
                "t-2", "s-1", "NATA-D1-261125-0002", "u-1",
                "2026-11-25T03:05:00Z", 128_000L, 123_000L, 150_000L, PosConstants.PaymentMethod.TUNAI);
        trx.discountAmount = 5_000L;
        trx.changeAmount = 27_000L;

        TransactionItemEntity item = new TransactionItemEntity(
                "i-2", "t-2", "p-1", "Indomie Goreng", "Dus",
                40, 1, 130_000L, 112_000L, 2_000L, 128_000L);

        CheckoutRepository.CheckoutReceipt receipt = new CheckoutRepository.CheckoutReceipt(
                trx, Collections.singletonList(item), store, "Kasir Rina", null);

        String wa = ReceiptFormatter.formatWhatsAppReceipt(receipt);
        // Pastikan Subtotal (128.000) - Diskon (5.000) == TOTAL (123.000), bukan double-count 7.000!
        assertTrue(wa.contains("Subtotal  : Rp128.000"));
        assertTrue(wa.contains("Diskon    : Rp5.000"));
        assertTrue(wa.contains("Hemat     : Rp7.000 (termasuk diskon item)"));
        assertTrue(wa.contains("*TOTAL    : Rp123.000*"));
    }

    @Test
    public void profitLossCsv_neutralizesFormulaInjectionAndRespectsZoneId() {
        ProfitLossReportService.ReportTransactionRow row = new ProfitLossReportService.ReportTransactionRow(
                "NATA-D1-261125-0001",
                "2026-11-24T17:30:00Z", // 25 Nov 2026 00:30 WIB
                "+KasirJahat",
                PosConstants.PaymentMethod.TUNAI,
                PosConstants.TransactionStatus.COMPLETED,
                10_000L, 0L, 10_000L, 7_000L, 3_000L);

        ProfitLossReportService.MonthlyProfitLossReport report =
                new ProfitLossReportService.MonthlyProfitLossReport(
                        "=CMD|' /C calc'!A0",
                        2026, 11, "November 2026",
                        10_000L, 0L, 7_000L, 3_000L, 0L,
                        1, 0,
                        Collections.emptyList(),
                        Collections.singletonList(row),
                        Collections.emptyList(),
                        Collections.emptyList());

        String summaryCsv = ProfitLossReportService.buildSummaryCsv(report);
        assertTrue(summaryCsv.contains("Toko,'=CMD|' /C calc'!A0"));

        String trxCsv = ProfitLossReportService.buildTransactionsCsv(report, ZoneId.of("Asia/Jakarta"));
        assertTrue(trxCsv.contains("25 Nov 2026 00:30"));
        assertTrue(trxCsv.contains(",'+KasirJahat,"));
    }

    @Test
    public void csvParser_handlesUtf8BomQuotedCommasAndEscapedQuotes() {
        String bomHeader = "\uFEFFnama,barcode,kategori,satuan_dasar,hpp,harga_jual,stok,min_stok,expired_date";
        List<String> headerCols = CsvParser.parseLine(bomHeader);
        assertTrue(CsvParser.isProductImportHeader(headerCols));
        assertEquals("nama", headerCols.get(0));

        String quotedRow = "\"Gula Pasir, 1kg\",899001,\"Sembako, Pokok\",\"Pcs \"\"Ecer\"\"\",12000,15000,20,5,";
        List<String> cols = CsvParser.parseLine(quotedRow);
        assertEquals(9, cols.size());
        assertEquals("Gula Pasir, 1kg", cols.get(0));
        assertEquals("899001", cols.get(1));
        assertEquals("Sembako, Pokok", cols.get(2));
        assertEquals("Pcs \"Ecer\"", cols.get(3));
        assertEquals("12000", cols.get(4));
        assertEquals("15000", cols.get(5));
        assertEquals("20", cols.get(6));
    }

    @Test
    public void profitLossThreeSheetCsv_includesStockAndKasbonWithFormulaInjectionProtection() {
        ProfitLossReportService.ReportStockRow stockRow = new ProfitLossReportService.ReportStockRow(
                "=SUM(A1), Gula", "Sembako", "Kg", 10, 3, 12_000L, 15_000L);
        ProfitLossReportService.ReportKasbonRow kasbonRow = new ProfitLossReportService.ReportKasbonRow(
                "@Bu Ani, RT 01", "08123456", "Jl. Mawar, No. 2",
                "NATA-D1-261125-0001", 50_000L, 20_000L, 30_000L);

        ProfitLossReportService.MonthlyProfitLossReport report =
                new ProfitLossReportService.MonthlyProfitLossReport(
                        "Toko KASA",
                        2026, 11, "November 2026",
                        50_000L, 0L, 35_000L, 15_000L, 30_000L,
                        1, 0,
                        Collections.emptyList(),
                        Collections.emptyList(),
                        Collections.singletonList(stockRow),
                        Collections.singletonList(kasbonRow));

        String workbook = ProfitLossReportService.buildFullThreeSheetCsv(report, ZoneOffset.UTC);
        assertTrue(workbook.contains("=== SHEET 1: RINGKASAN LABA/RUGI ==="));
        assertTrue(workbook.contains("=== SHEET 2: RINCIAN TRANSAKSI ==="));
        assertTrue(workbook.contains("=== SHEET 3: STOK & PIUTANG KASBON ==="));
        assertTrue(workbook.contains("BAGIAN A: STOK PRODUK AKTIF"));
        assertTrue(workbook.contains("BAGIAN B: PIUTANG KASBON BELUM LUNAS"));
        // Pastikan formula injection dinetralkan dan kolom berkoma dibungkus tanda kutip
        assertTrue(workbook.contains("\"'=SUM(A1), Gula\",Sembako,10,3,Kg,12000,15000,120000"));
        assertTrue(workbook.contains("\"'@Bu Ani, RT 01\",08123456,\"Jl. Mawar, No. 2\",NATA-D1-261125-0001,50000,20000,30000"));
    }

    @Test
    public void cartManager_reconcileWithCatalog_refreshesPriceClampsStockAndPrunesArchived() {
        ProductEntity prodA = new ProductEntity("p-a", "s-1", "Gula 1kg", 12_000L, 15_000L);
        prodA.baseUnit = "Kg";
        prodA.stockQty = 10;
        ProductUnitEntity unitA = new ProductUnitEntity("u-a", "p-a", "Kg", 1, 15_000L, true);

        ProductEntity prodB = new ProductEntity("p-b", "s-1", "Sabun", 2_000L, 3_000L);
        prodB.baseUnit = "Pcs";
        prodB.stockQty = 5;
        ProductUnitEntity unitB = new ProductUnitEntity("u-b", "p-b", "Pcs", 1, 3_000L, true);

        CartManager cart = new CartManager();
        assertTrue(cart.addItem(prodA, unitA, 5).success);
        assertTrue(cart.addItem(prodB, unitB, 2).success);
        assertTrue(cart.setOrderDiscount(60_000L).success);

        // Katalog diperbarui: prodA harga naik jadi 16.000 & stok turun jadi 3; prodB diarsipkan (hilang dari aktif)
        ProductEntity freshA = new ProductEntity("p-a", "s-1", "Gula 1kg Baru", 13_000L, 16_000L);
        freshA.baseUnit = "Kg";
        freshA.stockQty = 3;
        ProductUnitEntity freshUnitA = new ProductUnitEntity("u-a-new", "p-a", "Kg", 1, 16_000L, true);
        java.util.Map<String, ProductWithUnits> catalog = Collections.singletonMap(
                "p-a", new ProductWithUnits(freshA, Collections.singletonList(freshUnitA)));

        int changes = cart.reconcileWithCatalog(catalog);
        assertEquals(2, changes); // prodA berubah + prodB dihapus
        assertEquals(1, cart.getState().items.size());
        assertEquals(3, cart.getState().items.get(0).qty);
        assertEquals(16_000L, cart.getState().items.get(0).unit.unitPrice);
        assertEquals(48_000L, cart.getState().getSubtotal());
        // Order discount 60.000 otomatis di-clamp ke subtotal baru 48.000
        assertEquals(48_000L, cart.getState().orderDiscount);
        assertEquals(0L, cart.getState().getTotalAmount());
    }

    @Test
    public void receiptFormatter_formatThermalPreview_matchesEscPosAndShowsVoidWatermark() {
        StoreEntity store = new StoreEntity("s-1", "Warung KASA");
        store.address = "Jl. Kenanga No. 5";
        store.paperSize = PosConstants.PAPER_SIZE_58MM;

        TransactionEntity trx = new TransactionEntity(
                "t-preview", "s-1", "NATA-D1-261125-0010", "u-1",
                "2026-11-25T03:05:00Z", 135_000L, 130_000L, 150_000L, PosConstants.PaymentMethod.TUNAI);
        trx.discountAmount = 5_000L;
        trx.changeAmount = 20_000L;
        trx.status = PosConstants.TransactionStatus.VOID;
        trx.voidReason = "Salah input satuan";

        TransactionItemEntity item = new TransactionItemEntity(
                "i-1", "t-preview", "p-1", "Minyak Goreng Kemasan Botol 2L", "Botol",
                1, 1, 137_000L, 120_000L, 2_000L, 135_000L);

        CheckoutRepository.CheckoutReceipt receipt = new CheckoutRepository.CheckoutReceipt(
                trx, Collections.singletonList(item), store, "Pemilik", null);

        String preview58 = ReceiptFormatter.formatThermalPreview(receipt, PosConstants.PAPER_SIZE_58MM);
        assertTrue(preview58.contains("WARUNG KASA"));
        assertTrue(preview58.contains("[STATUS: VOID - DIBATALKAN]"));
        assertTrue(preview58.contains("Alasan Void: Salah input satuan"));
        assertTrue(preview58.contains("Rp135.000"));
        assertTrue(preview58.contains("Rp130.000"));
        assertTrue(preview58.contains("Rp20.000"));

        // Every line must stay within 32 columns on 58mm paper
        for (String line : preview58.split("\n")) {
            assertTrue("Baris melebihi 32 kolom: " + line, line.length() <= 32);
        }
    }
}
