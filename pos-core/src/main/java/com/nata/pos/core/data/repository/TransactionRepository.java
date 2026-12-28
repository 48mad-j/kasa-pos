package com.nata.pos.core.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.KasbonPaymentEntity;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.SyncQueueEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.util.ChunkedQuery;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.TimeProvider;
import com.nata.pos.core.util.UnitConverter;
import com.nata.pos.core.util.UuidGenerator;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Repository Riwayat Transaksi, Void ACID (khusus Master, anti-double-void),
 * Buku Kasbon, Cicilan Kasbon ACID, dan kalkulasi Laba Akrual + Piutang Belum Tertagih.
 */
public class TransactionRepository {
    private final PosDatabase db;
    private final TimeProvider timeProvider;
    private final ZoneId zoneId;
    private final Gson gson = new Gson();

    public TransactionRepository(@NonNull PosDatabase db) {
        this(db, TimeProvider.system(), ZoneId.systemDefault());
    }

    public TransactionRepository(@NonNull PosDatabase db, @NonNull TimeProvider timeProvider) {
        this(db, timeProvider, ZoneId.systemDefault());
    }

    public TransactionRepository(
            @NonNull PosDatabase db,
            @NonNull TimeProvider timeProvider,
            @NonNull ZoneId zoneId) {
        this.db = db;
        this.timeProvider = timeProvider;
        this.zoneId = zoneId;
    }

    public enum HistoryFilter {
        TODAY("Hari Ini"),
        SEVEN_DAYS("7 Hari"),
        MONTH("Bulan"),
        VOIDED("Void");

        public final String label;

        HistoryFilter(String label) {
            this.label = label;
        }
    }

    public static final class TransactionSummary {
        @NonNull public final TransactionEntity transaction;
        @NonNull public final String cashierName;
        public final int itemCount;
        @Nullable public final KasbonRecordEntity kasbon;

        public TransactionSummary(
                @NonNull TransactionEntity transaction,
                @NonNull String cashierName,
                int itemCount,
                @Nullable KasbonRecordEntity kasbon) {
            this.transaction = transaction;
            this.cashierName = cashierName;
            this.itemCount = itemCount;
            this.kasbon = kasbon;
        }
    }

    public static final class TransactionDetail {
        @NonNull public final TransactionEntity transaction;
        @NonNull public final List<TransactionItemEntity> items;
        @NonNull public final StoreEntity store;
        @NonNull public final String cashierName;
        @Nullable public final String voidByUserName;
        @Nullable public final KasbonRecordEntity kasbon;

        public TransactionDetail(
                @NonNull TransactionEntity transaction,
                @NonNull List<TransactionItemEntity> items,
                @NonNull StoreEntity store,
                @NonNull String cashierName,
                @Nullable String voidByUserName,
                @Nullable KasbonRecordEntity kasbon) {
            this.transaction = transaction;
            this.items = items;
            this.store = store;
            this.cashierName = cashierName;
            this.voidByUserName = voidByUserName;
            this.kasbon = kasbon;
        }

        @NonNull
        public CheckoutRepository.CheckoutReceipt toCheckoutReceipt() {
            return new CheckoutRepository.CheckoutReceipt(transaction, items, store, cashierName, kasbon);
        }
    }

    public static final class KasbonPaymentDetail {
        @NonNull public final KasbonPaymentEntity payment;
        @NonNull public final String receivedByUserName;

        public KasbonPaymentDetail(
                @NonNull KasbonPaymentEntity payment,
                @NonNull String receivedByUserName) {
            this.payment = payment;
            this.receivedByUserName = receivedByUserName;
        }
    }

    public static final class KasbonWithDetails {
        @NonNull public final KasbonRecordEntity record;
        @NonNull public final TransactionEntity transaction;
        @NonNull public final List<KasbonPaymentDetail> payments;

        public KasbonWithDetails(
                @NonNull KasbonRecordEntity record,
                @NonNull TransactionEntity transaction,
                @NonNull List<KasbonPaymentDetail> payments) {
            this.record = record;
            this.transaction = transaction;
            this.payments = payments;
        }

        public long getRemainingDebt() {
            return Math.max(0L, record.totalDebt - record.paidDebt);
        }
    }

    public static final class AccrualProfitSnapshot {
        public final long grossRevenue;
        public final long totalDiscount;
        public final long totalHpp;
        public final long netProfit;
        public final long uncollectedReceivables;

        public AccrualProfitSnapshot(
                long grossRevenue,
                long totalDiscount,
                long totalHpp,
                long netProfit,
                long uncollectedReceivables) {
            this.grossRevenue = grossRevenue;
            this.totalDiscount = totalDiscount;
            this.totalHpp = totalHpp;
            this.netProfit = netProfit;
            this.uncollectedReceivables = uncollectedReceivables;
        }
    }

    @NonNull
    public List<TransactionSummary> getTransactions(
            @NonNull String storeId,
            @NonNull HistoryFilter filter) {
        return db.runInTransaction(() -> {
            ZonedDateTime nowLocal = timeProvider.nowUtc().atZone(zoneId);
            ZonedDateTime startOfToday = nowLocal.toLocalDate().atStartOfDay(zoneId);

            List<TransactionEntity> rows;
            switch (filter) {
                case VOIDED:
                    rows = db.transactionDao().getForStoreByStatus(storeId, PosConstants.TransactionStatus.VOID);
                    break;
                case SEVEN_DAYS:
                    rows = db.transactionDao().getForStoreSince(
                            storeId, TimeProvider.formatUtcIso8601(startOfToday.minusDays(6).toInstant()));
                    break;
                case MONTH:
                    rows = db.transactionDao().getForStoreSince(
                            storeId, TimeProvider.formatUtcIso8601(startOfToday.withDayOfMonth(1).toInstant()));
                    break;
                case TODAY:
                default:
                    rows = db.transactionDao().getForStoreSince(
                            storeId, TimeProvider.formatUtcIso8601(startOfToday.toInstant()));
                    break;
            }

            if (rows.isEmpty()) return Collections.emptyList();

            Map<String, String> userNames = loadUserNamesMap(storeId);
            List<String> trxIds = new ArrayList<>(rows.size());
            for (TransactionEntity r : rows) trxIds.add(r.trxId);

            List<TransactionItemEntity> allItems = ChunkedQuery.fetchInChunks(
                    trxIds, db.transactionDao()::getItemsForTransactions);
            Map<String, Integer> itemCountByTrx = new HashMap<>();
            for (TransactionItemEntity item : allItems) {
                itemCountByTrx.merge(item.trxId, item.qty, Integer::sum);
            }

            List<KasbonRecordEntity> allKasbons = ChunkedQuery.fetchInChunks(
                    trxIds, db.kasbonDao()::getByTrxIds);
            Map<String, KasbonRecordEntity> kasbonByTrx = new HashMap<>();
            for (KasbonRecordEntity k : allKasbons) {
                kasbonByTrx.put(k.trxId, k);
            }

            List<TransactionSummary> summaries = new ArrayList<>(rows.size());
            for (TransactionEntity trx : rows) {
                summaries.add(new TransactionSummary(
                        trx,
                        userNames.getOrDefault(trx.cashierId, "Kasir"),
                        itemCountByTrx.getOrDefault(trx.trxId, 0),
                        kasbonByTrx.get(trx.trxId)));
            }
            return summaries;
        });
    }

    @Nullable
    public TransactionDetail getTransactionDetail(@NonNull String trxId) {
        return db.runInTransaction(() -> {
            TransactionEntity trx = db.transactionDao().getById(trxId);
            if (trx == null) return null;
            StoreEntity store = db.storeDao().getById(trx.storeId);
            if (store == null) return null;

            List<TransactionItemEntity> items = db.transactionDao().getItemsForTransaction(trxId);
            KasbonRecordEntity kasbon = db.kasbonDao().getByTrxId(trxId);
            Map<String, String> userNames = loadUserNamesMap(trx.storeId);

            return new TransactionDetail(
                    trx,
                    items,
                    store,
                    userNames.getOrDefault(trx.cashierId, "Kasir"),
                    trx.voidByUserId != null ? userNames.get(trx.voidByUserId) : null,
                    kasbon);
        });
    }

    /**
     * Membatalkan (VOID) transaksi khusus Role Master dalam 1 blok ACID (TC-07):
     * - Proteksi RBAC keras (melempar {@code UnauthorizedRoleException} jika Kasir)
     * - Alasan wajib min. 5 karakter & cek anti-double-void
     * - Mengubah status {@code transactions = 'VOID'} (no hard-delete)
     * - Mengembalikan stok {@code qty * conversion_qty_snapshot} + audit log {@code VOID_RESTORE}
     * - Mengubah {@code kasbon_records} terkait (jika ada) menjadi {@code VOID}
     */
    @NonNull
    public TransactionDetail voidTransaction(
            @NonNull String trxId,
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String reason) {
        RbacGuard.assertMasterAccess(actorRole, "membatalkan (Void) transaksi");
        String cleanReason = reason.trim();
        if (cleanReason.length() < PosConstants.MIN_VOID_REASON_LENGTH) {
            throw new PosValidationException("Alasan pembatalan (Void) wajib diisi minimal 5 karakter.");
        }

        db.runInTransaction(() -> {
            TransactionEntity trx = db.transactionDao().getById(trxId);
            if (trx == null) {
                throw new PosValidationException("Transaksi tidak ditemukan.");
            }
            UserEntity actor = db.userDao().getById(actorUserId);
            if (actor == null || !actor.isActive || !trx.storeId.equals(actor.storeId)) {
                throw new PosValidationException("Akun Master aktif tidak ditemukan pada toko ini.");
            }
            RbacGuard.assertMasterAccess(actor.role, "membatalkan (Void) transaksi");

            if (!PosConstants.TransactionStatus.COMPLETED.equals(trx.status)) {
                throw new PosValidationException("Transaksi ini sudah dibatalkan (VOID) sebelumnya.");
            }

            KasbonRecordEntity kasbon = db.kasbonDao().getByTrxId(trx.trxId);
            if (kasbon != null && kasbon.paidDebt > 0L) {
                throw new PosValidationException(
                        "Transaksi kasbon ini sudah memiliki cicilan masuk sebesar "
                                + CurrencyFormatter.formatRupiah(kasbon.paidDebt)
                                + " (" + kasbon.status
                                + ") sehingga tidak dapat di-VOID langsung.");
            }

            StoreEntity store = db.storeDao().getById(trx.storeId);
            boolean isPro = store != null && PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String nowIso = timeProvider.nowUtcIso8601();

            db.transactionDao().markVoid(trx.trxId, cleanReason, actor.userId, nowIso, syncStatus);

            if (isPro) {
                TransactionEntity updatedTrx = db.transactionDao().getById(trx.trxId);
                if (updatedTrx != null) {
                    enqueueSync("transactions", updatedTrx.trxId, PosConstants.SyncOperation.UPSERT, updatedTrx, nowIso);
                }
            }

            List<TransactionItemEntity> items = db.transactionDao().getItemsForTransaction(trx.trxId);
            Set<String> itemProductIds = new LinkedHashSet<>();
            for (TransactionItemEntity item : items) {
                itemProductIds.add(item.productId);
            }
            List<ProductEntity> fetchedProducts = ChunkedQuery.fetchInChunks(
                    itemProductIds, db.productDao()::getProductsByIds);
            Map<String, ProductEntity> productsById = new HashMap<>(fetchedProducts.size());
            for (ProductEntity p : fetchedProducts) {
                productsById.put(p.productId, p);
            }

            Map<String, ProductEntity> modifiedProducts = new LinkedHashMap<>();
            List<StockPriceLogEntity> createdLogs = new ArrayList<>(items.size());

            for (TransactionItemEntity item : items) {
                ProductEntity product = productsById.get(item.productId);
                if (product == null) continue;

                int restoredBase;
                int oldStock = product.stockQty;
                int newStock;
                try {
                    restoredBase = UnitConverter.toBaseUnits(item.qty, item.conversionQtySnapshot);
                    newStock = Math.addExact(oldStock, restoredBase);
                } catch (ArithmeticException e) {
                    throw new PosValidationException(
                            "Pengembalian stok Void melebihi batas maksimum stok untuk " + product.name + ".");
                }

                db.productDao().updateStock(product.productId, newStock, syncStatus, nowIso);
                product.stockQty = newStock;
                product.syncStatus = syncStatus;
                product.updatedAt = nowIso;
                modifiedProducts.put(product.productId, product);

                String logId = UuidGenerator.nextUuidV4();
                StockPriceLogEntity log = new StockPriceLogEntity(
                        logId, trx.storeId, product.productId,
                        actor.userId, actor.role, PosConstants.StockActionType.VOID_RESTORE);
                log.stockDelta = restoredBase;
                log.oldValue = oldStock;
                log.newValue = newStock;
                log.note = "Void " + trx.invoiceNo + " (+" + restoredBase + " " + product.baseUnit + "): " + cleanReason;
                log.createdAt = nowIso;
                log.syncStatus = syncStatus;
                db.stockLogDao().insert(log);
                createdLogs.add(log);
            }

            if (isPro) {
                // Antrekan 1 snapshot final per produk (mencegah overwite stok basi akibat UUID acak di sync_queue)
                for (ProductEntity updatedProd : modifiedProducts.values()) {
                    enqueueSync("products", updatedProd.productId, PosConstants.SyncOperation.UPSERT, updatedProd, nowIso);
                }
                for (StockPriceLogEntity log : createdLogs) {
                    enqueueSync("stock_price_logs", log.logId, PosConstants.SyncOperation.DELTA, log, nowIso);
                }
            }

            if (kasbon != null) {
                db.kasbonDao().markVoid(kasbon.kasbonId, syncStatus, nowIso);
                if (isPro) {
                    kasbon.status = PosConstants.KasbonStatus.VOID;
                    kasbon.syncStatus = syncStatus;
                    kasbon.updatedAt = nowIso;
                    enqueueSync("kasbon_records", kasbon.kasbonId, PosConstants.SyncOperation.UPSERT, kasbon, nowIso);
                }
            }
        });

        TransactionDetail detail = getTransactionDetail(trxId);
        if (detail == null) throw new IllegalStateException("Detail transaksi tidak ditemukan pasca Void");
        return detail;
    }

    @NonNull
    public List<KasbonWithDetails> getKasbonRecords(@NonNull String storeId, boolean includeVoid) {
        return db.runInTransaction(() -> {
            List<KasbonRecordEntity> records = includeVoid
                    ? db.kasbonDao().getAllForStore(storeId)
                    : db.kasbonDao().getNonVoidForStore(storeId);
            if (records.isEmpty()) return Collections.emptyList();

            Map<String, String> userNames = loadUserNamesMap(storeId);
            List<String> trxIds = new ArrayList<>(records.size());
            List<String> kasbonIds = new ArrayList<>(records.size());
            for (KasbonRecordEntity r : records) {
                trxIds.add(r.trxId);
                kasbonIds.add(r.kasbonId);
            }

            List<TransactionEntity> trxs = ChunkedQuery.fetchInChunks(trxIds, db.transactionDao()::getByIds);
            Map<String, TransactionEntity> trxById = new HashMap<>();
            for (TransactionEntity t : trxs) trxById.put(t.trxId, t);

            List<KasbonPaymentEntity> allPayments = ChunkedQuery.fetchInChunks(
                    kasbonIds, db.kasbonDao()::getPaymentsForKasbons);
            Map<String, List<KasbonPaymentDetail>> payByKasbon = new HashMap<>();
            for (KasbonPaymentEntity p : allPayments) {
                payByKasbon
                        .computeIfAbsent(p.kasbonId, k -> new ArrayList<>())
                        .add(new KasbonPaymentDetail(p, userNames.getOrDefault(p.receivedByUserId, "Kasir")));
            }

            List<KasbonWithDetails> result = new ArrayList<>(records.size());
            for (KasbonRecordEntity r : records) {
                TransactionEntity trx = trxById.get(r.trxId);
                if (trx != null) {
                    result.add(new KasbonWithDetails(
                            r, trx, payByKasbon.getOrDefault(r.kasbonId, Collections.emptyList())));
                }
            }
            return result;
        });
    }

    /** Memuat detail 1 catatan kasbon beserta transaksi & riwayat cicilannya secara efisien (O(1)). */
    @Nullable
    public KasbonWithDetails getKasbonDetail(@NonNull String storeId, @NonNull String kasbonId) {
        return db.runInTransaction(() -> {
            KasbonRecordEntity record = db.kasbonDao().getByIdAndStore(kasbonId, storeId);
            if (record == null) return null;
            TransactionEntity trx = db.transactionDao().getById(record.trxId);
            if (trx == null) return null;

            List<KasbonPaymentEntity> payments = db.kasbonDao()
                    .getPaymentsForKasbons(Collections.singletonList(kasbonId));
            Map<String, String> userNames = loadUserNamesMap(storeId);
            List<KasbonPaymentDetail> paymentDetails = new ArrayList<>(payments.size());
            for (KasbonPaymentEntity p : payments) {
                paymentDetails.add(new KasbonPaymentDetail(p, userNames.getOrDefault(p.receivedByUserId, "Kasir")));
            }
            return new KasbonWithDetails(record, trx, paymentDetails);
        });
    }

    /** Mencatat cicilan Kasbon dalam 1 blok ACID (otomatis LUNAS bila paidDebt == totalDebt). */
    @NonNull
    public KasbonWithDetails recordKasbonPayment(
            @NonNull String storeId,
            @NonNull String kasbonId,
            long amount,
            @NonNull String paymentMethod,
            @NonNull String receivedByUserId,
            @Nullable String note) {
        if (!PosConstants.PaymentMethod.KASBON_PAYMENT_VALUES.contains(paymentMethod)) {
            throw new PosValidationException("Metode bayar cicilan tidak valid: " + paymentMethod);
        }
        if (amount <= 0) {
            throw new PosValidationException("Nominal cicilan harus lebih besar dari Rp0.");
        }

        db.runInTransaction(() -> {
            UserEntity receiver = db.userDao().getById(receivedByUserId);
            if (receiver == null || !receiver.isActive || !storeId.equals(receiver.storeId)) {
                throw new PosValidationException("Akun penerima pembayaran kasbon tidak aktif atau tidak valid.");
            }
            KasbonRecordEntity record = db.kasbonDao().getByIdAndStore(kasbonId, storeId);
            if (record == null) {
                throw new PosValidationException("Catatan kasbon tidak ditemukan.");
            }
            if (PosConstants.KasbonStatus.VOID.equals(record.status)) {
                throw new PosValidationException("Kasbon ini sudah berstatus VOID dan tidak dapat dicicil.");
            }
            if (PosConstants.KasbonStatus.LUNAS.equals(record.status)) {
                throw new PosValidationException("Kasbon pelanggan ini sudah lunas.");
            }
            long remaining = record.totalDebt - record.paidDebt;
            if (amount > remaining) {
                throw new PosValidationException(
                        "Nominal cicilan (" + CurrencyFormatter.formatRupiah(amount)
                                + ") melebihi sisa piutang (" + CurrencyFormatter.formatRupiah(remaining) + ").");
            }

            StoreEntity store = db.storeDao().getById(storeId);
            boolean isPro = store != null && PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String nowIso = timeProvider.nowUtcIso8601();

            String paymentId = UuidGenerator.nextUuidV4();
            KasbonPaymentEntity payment = new KasbonPaymentEntity(
                    paymentId, kasbonId, storeId, amount, paymentMethod, receiver.userId);
            payment.paidAt = nowIso;
            payment.note = (note == null || note.trim().isEmpty()) ? null : note.trim();
            payment.syncStatus = syncStatus;
            db.kasbonDao().insertPayment(payment);

            long newPaidDebt = Math.addExact(record.paidDebt, amount);
            String newStatus = newPaidDebt >= record.totalDebt
                    ? PosConstants.KasbonStatus.LUNAS
                    : PosConstants.KasbonStatus.BELUM_LUNAS;
            db.kasbonDao().updatePaymentProgress(kasbonId, newPaidDebt, newStatus, syncStatus, nowIso);

            if (isPro) {
                record.paidDebt = newPaidDebt;
                record.status = newStatus;
                record.syncStatus = syncStatus;
                record.updatedAt = nowIso;
                enqueueSync("kasbon_records", kasbonId, PosConstants.SyncOperation.UPSERT, record, nowIso);
                enqueueSync("kasbon_payments", paymentId, PosConstants.SyncOperation.UPSERT, payment, nowIso);
            }
        });

        KasbonWithDetails detail = getKasbonDetail(storeId, kasbonId);
        if (detail == null) {
            throw new IllegalStateException("Kasbon tidak ditemukan pasca pembayaran");
        }
        return detail;
    }

    /** Menghitung ringkasan Laba/Rugi berbasis Akrual + baris Piutang Belum Tertagih (TC-06). */
    @NonNull
    public AccrualProfitSnapshot calculateAccrualProfit(@NonNull String storeId) {
        return db.runInTransaction(() -> {
            List<TransactionEntity> completed = db.transactionDao()
                    .getForStoreByStatus(storeId, PosConstants.TransactionStatus.COMPLETED);

            long grossRevenue = 0L;
            long totalDiscount = 0L;
            long totalHpp = 0L;

            if (!completed.isEmpty()) {
                List<String> trxIds = new ArrayList<>(completed.size());
                long orderDiscounts = 0L;
                for (TransactionEntity t : completed) {
                    trxIds.add(t.trxId);
                    orderDiscounts = Math.addExact(orderDiscounts, t.discountAmount);
                }
                List<TransactionItemEntity> items = ChunkedQuery.fetchInChunks(
                        trxIds, db.transactionDao()::getItemsForTransactions);
                long itemDiscounts = 0L;
                for (TransactionItemEntity item : items) {
                    grossRevenue = Math.addExact(grossRevenue, Math.multiplyExact((long) item.qty, item.sellPriceSnapshot));
                    itemDiscounts = Math.addExact(itemDiscounts, item.itemDiscount);
                    totalHpp = Math.addExact(totalHpp, Math.multiplyExact((long) item.qty, item.costPriceSnapshot));
                }
                totalDiscount = Math.addExact(orderDiscounts, itemDiscounts);
            }

            List<KasbonRecordEntity> unpaid = db.kasbonDao().getUnpaidForStore(storeId);
            long uncollected = 0L;
            for (KasbonRecordEntity k : unpaid) {
                uncollected = Math.addExact(uncollected, Math.max(0L, k.totalDebt - k.paidDebt));
            }

            return new AccrualProfitSnapshot(
                    grossRevenue,
                    totalDiscount,
                    totalHpp,
                    grossRevenue - totalDiscount - totalHpp,
                    uncollected);
        });
    }

    @NonNull
    private Map<String, String> loadUserNamesMap(@NonNull String storeId) {
        List<UserEntity> users = db.userDao().getAllForStore(storeId);
        Map<String, String> map = new HashMap<>(users.size());
        for (UserEntity u : users) {
            map.put(u.userId, u.fullName);
        }
        return map;
    }

    private void enqueueSync(
            @NonNull String entityType,
            @NonNull String entityId,
            @NonNull String operation,
            @NonNull Object payload,
            @NonNull String nowIso) {
        SyncQueueEntity q = new SyncQueueEntity(
                UuidGenerator.nextUuidV4(), entityType, entityId, operation, gson.toJson(payload));
        q.createdAt = nowIso;
        db.syncQueueDao().insert(q);
    }
}
