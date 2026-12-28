package com.nata.pos.core.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.repository.PosValidationException;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.util.ChunkedQuery;
import com.nata.pos.core.util.TimeProvider;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Layanan Laporan Laba/Rugi Bulanan berbasis Akrual (khusus Role Master) dengan
 * kueri rentang tanggal terindeks ({@code idx_trx_store_date}), bucket 4 minggu,
 * baris terpisah Piutang Belum Tertagih, serta generator CSV murni Java (siap ekspor ke Excel/PDF).
 */
public class ProfitLossReportService {
    public static final String[] MONTH_NAMES_ID = {
        "Januari", "Februari", "Maret", "April", "Mei", "Juni",
        "Juli", "Agustus", "September", "Oktober", "November", "Desember"
    };

    private final PosDatabase db;
    private final ZoneId zoneId;

    public ProfitLossReportService(@NonNull PosDatabase db) {
        this(db, ZoneId.systemDefault());
    }

    public ProfitLossReportService(@NonNull PosDatabase db, @NonNull ZoneId zoneId) {
        this.db = db;
        this.zoneId = zoneId;
    }

    public static final class WeeklyProfitBucket {
        public final int weekNumber;
        @NonNull public final String label;
        @NonNull public final String dayRangeLabel;
        public final long revenue;
        public final long discount;
        public final long hpp;
        public final long profit;

        public WeeklyProfitBucket(
                int weekNumber,
                @NonNull String label,
                @NonNull String dayRangeLabel,
                long revenue,
                long discount,
                long hpp,
                long profit) {
            this.weekNumber = weekNumber;
            this.label = label;
            this.dayRangeLabel = dayRangeLabel;
            this.revenue = revenue;
            this.discount = discount;
            this.hpp = hpp;
            this.profit = profit;
        }
    }

    public static final class ReportTransactionRow {
        @NonNull public final String invoiceNo;
        @NonNull public final String trxDate;
        @NonNull public final String cashierName;
        @NonNull public final String paymentMethod;
        @NonNull public final String status;
        public final long subtotal;
        public final long discount;
        public final long totalAmount;
        public final long hpp;
        public final long profit;

        public ReportTransactionRow(
                @NonNull String invoiceNo,
                @NonNull String trxDate,
                @NonNull String cashierName,
                @NonNull String paymentMethod,
                @NonNull String status,
                long subtotal,
                long discount,
                long totalAmount,
                long hpp,
                long profit) {
            this.invoiceNo = invoiceNo;
            this.trxDate = trxDate;
            this.cashierName = cashierName;
            this.paymentMethod = paymentMethod;
            this.status = status;
            this.subtotal = subtotal;
            this.discount = discount;
            this.totalAmount = totalAmount;
            this.hpp = hpp;
            this.profit = profit;
        }
    }

    public static final class ReportStockRow {
        @NonNull public final String name;
        @NonNull public final String category;
        @NonNull public final String baseUnit;
        public final int stockQty;
        public final int minStock;
        public final long costPrice;
        public final long sellPrice;

        public ReportStockRow(
                @NonNull String name,
                @NonNull String category,
                @NonNull String baseUnit,
                int stockQty,
                int minStock,
                long costPrice,
                long sellPrice) {
            this.name = name;
            this.category = category;
            this.baseUnit = baseUnit;
            this.stockQty = stockQty;
            this.minStock = minStock;
            this.costPrice = costPrice;
            this.sellPrice = sellPrice;
        }

        public long getInventoryCostValue() {
            return Math.multiplyExact((long) stockQty, costPrice);
        }
    }

    public static final class ReportKasbonRow {
        @NonNull public final String customerName;
        @Nullable public final String customerPhone;
        @Nullable public final String customerAddress;
        @NonNull public final String invoiceNo;
        public final long totalDebt;
        public final long paidDebt;
        public final long remainingDebt;

        public ReportKasbonRow(
                @NonNull String customerName,
                @Nullable String customerPhone,
                @Nullable String customerAddress,
                @NonNull String invoiceNo,
                long totalDebt,
                long paidDebt,
                long remainingDebt) {
            this.customerName = customerName;
            this.customerPhone = customerPhone;
            this.customerAddress = customerAddress;
            this.invoiceNo = invoiceNo;
            this.totalDebt = totalDebt;
            this.paidDebt = paidDebt;
            this.remainingDebt = remainingDebt;
        }
    }

    public static final class MonthlyProfitLossReport {
        @NonNull public final String storeName;
        public final int year;
        public final int month;
        @NonNull public final String periodLabel;
        public final long grossRevenue;
        public final long totalDiscount;
        public final long totalHpp;
        public final long netProfit;
        public final long uncollectedReceivables;
        public final int completedCount;
        public final int voidedCount;
        @NonNull public final List<WeeklyProfitBucket> weeklyProfits;
        @NonNull public final List<ReportTransactionRow> transactions;
        @NonNull public final List<ReportStockRow> stocks;
        @NonNull public final List<ReportKasbonRow> unpaidKasbons;

        public MonthlyProfitLossReport(
                @NonNull String storeName,
                int year,
                int month,
                @NonNull String periodLabel,
                long grossRevenue,
                long totalDiscount,
                long totalHpp,
                long netProfit,
                long uncollectedReceivables,
                int completedCount,
                int voidedCount,
                @NonNull List<WeeklyProfitBucket> weeklyProfits,
                @NonNull List<ReportTransactionRow> transactions,
                @NonNull List<ReportStockRow> stocks,
                @NonNull List<ReportKasbonRow> unpaidKasbons) {
            this.storeName = storeName;
            this.year = year;
            this.month = month;
            this.periodLabel = periodLabel;
            this.grossRevenue = grossRevenue;
            this.totalDiscount = totalDiscount;
            this.totalHpp = totalHpp;
            this.netProfit = netProfit;
            this.uncollectedReceivables = uncollectedReceivables;
            this.completedCount = completedCount;
            this.voidedCount = voidedCount;
            this.weeklyProfits = weeklyProfits;
            this.transactions = transactions;
            this.stocks = stocks;
            this.unpaidKasbons = unpaidKasbons;
        }
    }

    @NonNull
    public static String formatPeriodLabel(int year, int month) {
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("Bulan harus antara 1 dan 12: " + month);
        }
        return MONTH_NAMES_ID[month - 1] + " " + year;
    }

    /**
     * Menyusun laporan Laba/Rugi bulanan dengan verifikasi akun Master aktif di database.
     */
    @NonNull
    public MonthlyProfitLossReport generateMonthlyReport(
            @NonNull String storeId,
            @NonNull String actorUserId,
            @NonNull String actorRole,
            int year,
            int month) {
        RbacGuard.assertMasterAccess(actorRole, "mengakses Laporan Laba/Rugi Bulanan");
        UserEntity actor = db.userDao().getById(actorUserId);
        if (actor == null || !actor.isActive || !storeId.equals(actor.storeId)) {
            throw new PosValidationException("Akun Master aktif tidak ditemukan pada toko ini.");
        }
        RbacGuard.assertMasterAccess(actor.role, "mengakses Laporan Laba/Rugi Bulanan");
        return generateMonthlyReport(storeId, actor.role, year, month);
    }

    /**
     * Menyusun laporan Laba/Rugi bulanan berbasis akrual untuk {@code year}-{@code month} lokal.
     * Menolak keras akses Role Kasir dengan {@code UnauthorizedRoleException}.
     */
    @NonNull
    public MonthlyProfitLossReport generateMonthlyReport(
            @NonNull String storeId,
            @NonNull String actorRole,
            int year,
            int month) {
        RbacGuard.assertMasterAccess(actorRole, "mengakses Laporan Laba/Rugi Bulanan");
        if (month < 1 || month > 12) {
            throw new PosValidationException("Bulan laporan tidak valid: " + month);
        }

        return db.runInTransaction(() -> {
            StoreEntity store = db.storeDao().getById(storeId);
            if (store == null) {
                throw new PosValidationException("Data toko tidak ditemukan.");
            }

            Map<String, String> userNames = new HashMap<>();
            for (UserEntity u : db.userDao().getAllForStore(storeId)) {
                userNames.put(u.userId, u.fullName);
            }

            ZonedDateTime startLocal = LocalDate.of(year, month, 1).atStartOfDay(zoneId);
            ZonedDateTime endLocal = LocalDate.of(year, month, 1).plusMonths(1).atStartOfDay(zoneId);

            // Gunakan indeks komposit idx_trx_store_date dengan margin +-1 hari UTC, lalu saring presisi bulan lokal
            String queryStartIso = TimeProvider.formatUtcIso8601(startLocal.minusDays(1).toInstant());
            String queryEndIso = TimeProvider.formatUtcIso8601(endLocal.plusDays(1).toInstant());

            List<TransactionEntity> candidateTrxs = db.transactionDao()
                    .getForStoreBetween(storeId, queryStartIso, queryEndIso);

            List<TransactionEntity> monthTrxs = new ArrayList<>();
            for (TransactionEntity trx : candidateTrxs) {
                Instant parsed = TimeProvider.tryParseIso(trx.trxDate);
                if (parsed == null) continue;
                ZonedDateTime local = parsed.atZone(zoneId);
                if (!local.isBefore(startLocal) && local.isBefore(endLocal)) {
                    monthTrxs.add(trx);
                }
            }

            Map<String, List<TransactionItemEntity>> itemsByTrx = new HashMap<>();
            if (!monthTrxs.isEmpty()) {
                List<String> trxIds = new ArrayList<>(monthTrxs.size());
                for (TransactionEntity t : monthTrxs) trxIds.add(t.trxId);
                List<TransactionItemEntity> allItems = ChunkedQuery.fetchInChunks(
                        trxIds, db.transactionDao()::getItemsForTransactions);
                for (TransactionItemEntity item : allItems) {
                    itemsByTrx.computeIfAbsent(item.trxId, k -> new ArrayList<>()).add(item);
                }
            }

            long grossRevenue = 0L;
            long totalDiscount = 0L;
            long totalHpp = 0L;
            int completedCount = 0;
            int voidedCount = 0;

            long[] weekRev = new long[4];
            long[] weekDisc = new long[4];
            long[] weekHpp = new long[4];

            List<ReportTransactionRow> trxRows = new ArrayList<>(monthTrxs.size());
            Map<String, String> invoiceByTrxId = new HashMap<>();

            for (TransactionEntity trx : monthTrxs) {
                invoiceByTrxId.put(trx.trxId, trx.invoiceNo);
                List<TransactionItemEntity> items = itemsByTrx.get(trx.trxId);
                long trxGross = 0L;
                long trxItemDiscount = 0L;
                long trxHpp = 0L;
                if (items != null) {
                    for (TransactionItemEntity item : items) {
                        trxGross = Math.addExact(trxGross, Math.multiplyExact((long) item.qty, item.sellPriceSnapshot));
                        trxItemDiscount = Math.addExact(trxItemDiscount, item.itemDiscount);
                        trxHpp = Math.addExact(trxHpp, Math.multiplyExact((long) item.qty, item.costPriceSnapshot));
                    }
                }
                long trxDiscount = Math.addExact(trx.discountAmount, trxItemDiscount);
                long trxProfit = trxGross - trxDiscount - trxHpp;
                boolean isCompleted = PosConstants.TransactionStatus.COMPLETED.equals(trx.status);

                trxRows.add(new ReportTransactionRow(
                        trx.invoiceNo,
                        trx.trxDate,
                        userNames.getOrDefault(trx.cashierId, "Kasir"),
                        trx.paymentMethod,
                        trx.status,
                        trxGross,
                        trxDiscount,
                        trx.totalAmount,
                        trxHpp,
                        isCompleted ? trxProfit : 0L));

                if (isCompleted) {
                    completedCount++;
                    grossRevenue = Math.addExact(grossRevenue, trxGross);
                    totalDiscount = Math.addExact(totalDiscount, trxDiscount);
                    totalHpp = Math.addExact(totalHpp, trxHpp);

                    Instant parsed = TimeProvider.tryParseIso(trx.trxDate);
                    int day = parsed != null ? parsed.atZone(zoneId).getDayOfMonth() : 1;
                    int bucketIdx = Math.min(3, Math.max(0, (day - 1) / 7));
                    weekRev[bucketIdx] = Math.addExact(weekRev[bucketIdx], trxGross);
                    weekDisc[bucketIdx] = Math.addExact(weekDisc[bucketIdx], trxDiscount);
                    weekHpp[bucketIdx] = Math.addExact(weekHpp[bucketIdx], trxHpp);
                } else if (PosConstants.TransactionStatus.VOID.equals(trx.status)) {
                    voidedCount++;
                }
            }

            int lastDayOfMonth = YearMonth.of(year, month).lengthOfMonth();
            String[] dayRanges = {
                "Tgl 1-7", "Tgl 8-14", "Tgl 15-21", "Tgl 22-" + lastDayOfMonth
            };
            List<WeeklyProfitBucket> weeklyProfits = new ArrayList<>(4);
            for (int i = 0; i < 4; i++) {
                weeklyProfits.add(new WeeklyProfitBucket(
                        i + 1,
                        "Mgg " + (i + 1),
                        dayRanges[i],
                        weekRev[i],
                        weekDisc[i],
                        weekHpp[i],
                        weekRev[i] - weekDisc[i] - weekHpp[i]));
            }

            // Baris terpisah: Piutang Belum Tertagih (kasbon BELUM_LUNAS)
            List<KasbonRecordEntity> unpaidEntities = db.kasbonDao().getUnpaidForStore(storeId);
            Set<String> missingTrxIds = new HashSet<>();
            for (KasbonRecordEntity k : unpaidEntities) {
                if (!invoiceByTrxId.containsKey(k.trxId)) {
                    missingTrxIds.add(k.trxId);
                }
            }
            if (!missingTrxIds.isEmpty()) {
                List<TransactionEntity> extraTrxs = ChunkedQuery.fetchInChunks(
                        missingTrxIds, db.transactionDao()::getByIds);
                for (TransactionEntity t : extraTrxs) {
                    invoiceByTrxId.put(t.trxId, t.invoiceNo);
                }
            }

            long uncollectedReceivables = 0L;
            List<ReportKasbonRow> unpaidKasbons = new ArrayList<>(unpaidEntities.size());
            for (KasbonRecordEntity k : unpaidEntities) {
                long rem = Math.max(0L, Math.min(k.totalDebt, k.totalDebt - k.paidDebt));
                uncollectedReceivables = Math.addExact(uncollectedReceivables, rem);
                unpaidKasbons.add(new ReportKasbonRow(
                        k.customerName,
                        k.customerPhone,
                        k.customerAddress,
                        invoiceByTrxId.getOrDefault(k.trxId, "-"),
                        k.totalDebt,
                        k.paidDebt,
                        rem));
            }

            List<ProductEntity> activeProducts = db.productDao().getActiveProducts(storeId);
            List<ReportStockRow> stocks = new ArrayList<>(activeProducts.size());
            for (ProductEntity p : activeProducts) {
                stocks.add(new ReportStockRow(
                        p.name, p.category, p.baseUnit, p.stockQty, p.minStock, p.costPrice, p.sellPrice));
            }

            return new MonthlyProfitLossReport(
                    store.storeName,
                    year,
                    month,
                    formatPeriodLabel(year, month),
                    grossRevenue,
                    totalDiscount,
                    totalHpp,
                    grossRevenue - totalDiscount - totalHpp,
                    uncollectedReceivables,
                    completedCount,
                    voidedCount,
                    weeklyProfits,
                    trxRows,
                    stocks,
                    unpaidKasbons);
        });
    }

    /** Mengekspor ringkasan Laba/Rugi & rincian mingguan menjadi CSV UTF-8 (siap buka di Excel/Sheets). */
    @NonNull
    public static String buildSummaryCsv(@NonNull MonthlyProfitLossReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("LAPORAN LABA/RUGI BULANAN — NATA POS\n");
        sb.append("Toko,").append(csvEscape(report.storeName)).append('\n');
        sb.append("Periode,").append(csvEscape(report.periodLabel)).append("\n\n");
        sb.append("Komponen,Nominal (Rp)\n");
        sb.append("Omzet Kotor (COMPLETED),").append(report.grossRevenue).append('\n');
        sb.append("Total Diskon,").append(report.totalDiscount).append('\n');
        sb.append("Total HPP (Snapshot),").append(report.totalHpp).append('\n');
        sb.append("Laba Bersih,").append(report.netProfit).append('\n');
        sb.append("Piutang Belum Tertagih (Kasbon),").append(report.uncollectedReceivables).append('\n');
        sb.append("Jumlah Transaksi Selesai,").append(report.completedCount).append('\n');
        sb.append("Jumlah Transaksi VOID,").append(report.voidedCount).append("\n\n");
        sb.append("Minggu,Rentang,Omzet,Diskon,HPP,Laba Bersih\n");
        for (WeeklyProfitBucket w : report.weeklyProfits) {
            sb.append(csvEscape(w.label)).append(',')
                    .append(csvEscape(w.dayRangeLabel)).append(',')
                    .append(w.revenue).append(',')
                    .append(w.discount).append(',')
                    .append(w.hpp).append(',')
                    .append(w.profit).append('\n');
        }
        return sb.toString();
    }

    /** Mengekspor rincian transaksi bulanan menjadi CSV UTF-8 memakai zona waktu service ini. */
    @NonNull
    public String exportTransactionsCsv(@NonNull MonthlyProfitLossReport report) {
        return buildTransactionsCsv(report, this.zoneId);
    }

    /** Mengekspor gabungan lengkap 3 sheet (Ringkasan, Transaksi, Stok & Piutang Kasbon) memakai zona waktu service ini. */
    @NonNull
    public String exportFullThreeSheetCsv(@NonNull MonthlyProfitLossReport report) {
        return buildFullThreeSheetCsv(report, this.zoneId);
    }

    /** Mengekspor rincian transaksi bulanan menjadi CSV UTF-8 (zona waktu perangkat). */
    @NonNull
    public static String buildTransactionsCsv(@NonNull MonthlyProfitLossReport report) {
        return buildTransactionsCsv(report, ZoneId.systemDefault());
    }

    /** Mengekspor rincian transaksi bulanan menjadi CSV UTF-8 sesuai {@link ZoneId} yang ditentukan. */
    @NonNull
    public static String buildTransactionsCsv(
            @NonNull MonthlyProfitLossReport report,
            @NonNull ZoneId zoneId) {
        StringBuilder sb = new StringBuilder();
        sb.append("No. Struk,Tanggal,Kasir,Metode,Status,Omzet Kotor,Diskon,Total Tagihan,HPP Snapshot,Laba Bersih\n");
        for (ReportTransactionRow t : report.transactions) {
            sb.append(csvEscape(t.invoiceNo)).append(',')
                    .append(csvEscape(ReceiptFormatter.formatReceiptTimestamp(t.trxDate, zoneId))).append(',')
                    .append(csvEscape(t.cashierName)).append(',')
                    .append(csvEscape(t.paymentMethod)).append(',')
                    .append(csvEscape(t.status)).append(',')
                    .append(t.subtotal).append(',')
                    .append(t.discount).append(',')
                    .append(t.totalAmount).append(',')
                    .append(t.hpp).append(',')
                    .append(t.profit).append('\n');
        }
        return sb.toString();
    }

    /**
     * Mengekspor Sheet 3 (Stok Aktif & Piutang Kasbon Belum Lunas) ke CSV UTF-8
     * dengan proteksi penuh {@link #csvEscape(String)} anti-kolom pecah & anti-formula injection.
     */
    @NonNull
    public static String buildStockAndKasbonCsv(@NonNull MonthlyProfitLossReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("BAGIAN A: STOK PRODUK AKTIF\n");
        sb.append("Produk,Kategori,Stok,Stok Min,Satuan,HPP,Harga Jual,Nilai Aset Modal\n");
        for (ReportStockRow s : report.stocks) {
            sb.append(csvEscape(s.name)).append(',')
                    .append(csvEscape(s.category)).append(',')
                    .append(s.stockQty).append(',')
                    .append(s.minStock).append(',')
                    .append(csvEscape(s.baseUnit)).append(',')
                    .append(s.costPrice).append(',')
                    .append(s.sellPrice).append(',')
                    .append(s.getInventoryCostValue()).append('\n');
        }
        sb.append("\nBAGIAN B: PIUTANG KASBON BELUM LUNAS\n");
        sb.append("Pelanggan,No. WA,Alamat,No. Struk,Total Piutang,Sudah Dibayar,Sisa Piutang\n");
        for (ReportKasbonRow k : report.unpaidKasbons) {
            sb.append(csvEscape(k.customerName)).append(',')
                    .append(csvEscape(k.customerPhone)).append(',')
                    .append(csvEscape(k.customerAddress)).append(',')
                    .append(csvEscape(k.invoiceNo)).append(',')
                    .append(k.totalDebt).append(',')
                    .append(k.paidDebt).append(',')
                    .append(k.remainingDebt).append('\n');
        }
        return sb.toString();
    }

    /** Mengekspor workbook gabungan lengkap 3 bagian (Ringkasan, Transaksi, Stok & Piutang Kasbon). */
    @NonNull
    public static String buildFullThreeSheetCsv(
            @NonNull MonthlyProfitLossReport report,
            @NonNull ZoneId zoneId) {
        StringBuilder workbook = new StringBuilder();
        workbook.append("\uFEFF")
                .append(csvEscape("=== SHEET 1: RINGKASAN LABA/RUGI ===")).append('\n')
                .append(buildSummaryCsv(report))
                .append('\n').append(csvEscape("=== SHEET 2: RINCIAN TRANSAKSI ===")).append('\n')
                .append(buildTransactionsCsv(report, zoneId))
                .append('\n').append(csvEscape("=== SHEET 3: STOK & PIUTANG KASBON ===")).append('\n')
                .append(buildStockAndKasbonCsv(report));
        return workbook.toString();
    }

    @NonNull
    public static String csvEscape(@Nullable String value) {
        if (value == null || value.isEmpty()) return "";
        String safe = value;
        char first = safe.charAt(0);
        char firstNonWs = 0;
        for (int i = 0; i < safe.length(); i++) {
            char c = safe.charAt(i);
            if (!Character.isWhitespace(c) && c != '\u00A0') {
                firstNonWs = c;
                break;
            }
        }
        // Cegah CSV Formula Injection saat dibuka di Excel / Google Sheets (termasuk leading whitespace/newline)
        boolean dangerousLead = first == '=' || first == '+' || first == '-' || first == '@'
                || first == '\t' || first == '\r' || first == '\n'
                || firstNonWs == '=' || firstNonWs == '+' || firstNonWs == '-' || firstNonWs == '@';
        if (dangerousLead) {
            safe = "'" + safe;
        }
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }
}
