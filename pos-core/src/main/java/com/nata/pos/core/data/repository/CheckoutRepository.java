package com.nata.pos.core.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.SyncQueueEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.domain.CartItem;
import com.nata.pos.core.domain.UnauthorizedRoleException;
import com.nata.pos.core.util.ChunkedQuery;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.TimeProvider;
import com.nata.pos.core.util.UnitConverter;
import com.nata.pos.core.util.UuidGenerator;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Repository Checkout ACID ({@code db.runInTransaction}):
 * <ol>
 *   <li>Validasi stok lintas satuan, diskon non-negatif, &amp; aturan metode bayar.</li>
 *   <li>Generate {@code invoice_no} anti-bentrok &amp; anti-overflow ({@code > 9999}).</li>
 *   <li>Simpan {@code transactions} ({@code COMPLETED}) &amp; {@code transaction_items} (HPP Snapshot).</li>
 *   <li>Potong {@code products.stock_qty} ({@code qty * conversion_qty}).</li>
 *   <li>Catat {@code stock_price_logs} ({@code SALE}, {@code stock_delta}).</li>
 *   <li>Buat {@code kasbon_records} jika metode {@code KASBON}.</li>
 *   <li>Antrekan {@code sync_queue} jika {@code stores.plan_type == 'PRO'}.</li>
 * </ol>
 */
public class CheckoutRepository {
    private final PosDatabase db;
    private final TimeProvider timeProvider;
    private final ZoneId zoneId;
    private final Gson gson = new Gson();

    public CheckoutRepository(@NonNull PosDatabase db) {
        this(db, TimeProvider.system(), ZoneId.systemDefault());
    }

    public CheckoutRepository(@NonNull PosDatabase db, @NonNull TimeProvider timeProvider) {
        this(db, timeProvider, ZoneId.systemDefault());
    }

    public CheckoutRepository(
            @NonNull PosDatabase db,
            @NonNull TimeProvider timeProvider,
            @NonNull ZoneId zoneId) {
        this.db = db;
        this.timeProvider = timeProvider;
        this.zoneId = zoneId;
    }

    public static final class CheckoutRequest {
        @NonNull public final String storeId;
        @NonNull public final String cashierId;
        @NonNull public final String cashierRole;
        @NonNull public final List<CartItem> items;
        @NonNull public final String paymentMethod;
        public final long orderDiscount;
        public final long paidAmount;
        @Nullable public final String customerName;
        @Nullable public final String customerPhone;
        @Nullable public final String customerAddress;

        public CheckoutRequest(
                @NonNull String storeId,
                @NonNull String cashierId,
                @NonNull String cashierRole,
                @NonNull List<CartItem> items,
                @NonNull String paymentMethod,
                long orderDiscount,
                long paidAmount,
                @Nullable String customerName,
                @Nullable String customerPhone,
                @Nullable String customerAddress) {
            this.storeId = storeId;
            this.cashierId = cashierId;
            this.cashierRole = cashierRole;
            this.items = items;
            this.paymentMethod = paymentMethod;
            this.orderDiscount = orderDiscount;
            this.paidAmount = paidAmount;
            this.customerName = customerName;
            this.customerPhone = customerPhone;
            this.customerAddress = customerAddress;
        }
    }

    public static final class CheckoutReceipt {
        @NonNull public final TransactionEntity transaction;
        @NonNull public final List<TransactionItemEntity> items;
        @NonNull public final StoreEntity store;
        @NonNull public final String cashierName;
        @Nullable public final KasbonRecordEntity kasbon;

        public CheckoutReceipt(
                @NonNull TransactionEntity transaction,
                @NonNull List<TransactionItemEntity> items,
                @NonNull StoreEntity store,
                @NonNull String cashierName,
                @Nullable KasbonRecordEntity kasbon) {
            this.transaction = transaction;
            this.items = items;
            this.store = store;
            this.cashierName = cashierName;
            this.kasbon = kasbon;
        }
    }

    public static final class TransactionProfitSummary {
        @NonNull public final String trxId;
        public final long grossRevenue;
        public final long totalDiscount;
        public final long totalHpp;
        public final long netProfit;

        public TransactionProfitSummary(
                @NonNull String trxId,
                long grossRevenue,
                long totalDiscount,
                long totalHpp,
                long netProfit) {
            this.trxId = trxId;
            this.grossRevenue = grossRevenue;
            this.totalDiscount = totalDiscount;
            this.totalHpp = totalHpp;
            this.netProfit = netProfit;
        }
    }

    @NonNull
    public CheckoutReceipt processCheckout(@NonNull CheckoutRequest request) {
        if (request.items.isEmpty()) {
            throw new PosValidationException("Keranjang belanja masih kosong.");
        }
        if (!PosConstants.PaymentMethod.ALL_VALUES.contains(request.paymentMethod)) {
            throw new PosValidationException("Metode pembayaran tidak valid: " + request.paymentMethod);
        }

        for (CartItem item : request.items) {
            if (item.qty < 1) {
                throw new PosValidationException("Jumlah item minimal 1.");
            }
            if (item.unit.conversionQty < 1 || item.unit.unitPrice < 0) {
                throw new PosValidationException("Konfigurasi satuan atau harga item tidak valid.");
            }
            long gross;
            try {
                gross = Math.multiplyExact((long) item.qty, item.unit.unitPrice);
            } catch (ArithmeticException e) {
                throw new PosValidationException("Nominal subtotal item melebihi batas perhitungan.");
            }
            if (item.itemDiscount < 0 || item.itemDiscount > gross) {
                throw new PosValidationException(
                        "Diskon item " + item.product.name + " tidak valid (maksimal "
                                + CurrencyFormatter.formatRupiah(gross) + ").");
            }
        }

        if (request.orderDiscount < 0) {
            throw new PosValidationException("Diskon total nota tidak boleh negatif.");
        }

        return db.runInTransaction(() -> {
            StoreEntity store = db.storeDao().getById(request.storeId);
            UserEntity cashier = db.userDao().getById(request.cashierId);
            if (store == null || cashier == null) {
                throw new PosValidationException("Data toko atau kasir tidak ditemukan.");
            }
            if (!store.storeId.equals(cashier.storeId)) {
                throw new PosValidationException("Akun kasir tidak terdaftar pada toko ini.");
            }
            if (!cashier.isActive) {
                throw new PosValidationException("Akun kasir sudah dinonaktifkan dan tidak dapat memproses transaksi.");
            }
            if (!cashier.role.equals(request.cashierRole)) {
                throw new UnauthorizedRoleException(
                        "Role kasir tidak sesuai dengan data akun di database.");
            }

            // 1. Batch-fetch produk & product_units otoritatif dari DB (anti N+1 & anti harga basi)
            Set<String> productIds = new LinkedHashSet<>();
            for (CartItem item : request.items) {
                productIds.add(item.product.productId);
            }

            List<ProductEntity> fetchedProducts = ChunkedQuery.fetchInChunks(
                    productIds, db.productDao()::getProductsByIds);
            Map<String, ProductEntity> dbProductsById = new HashMap<>(fetchedProducts.size());
            for (ProductEntity p : fetchedProducts) {
                if (request.storeId.equals(p.storeId) && !p.isArchived) {
                    dbProductsById.put(p.productId, p);
                }
            }
            if (dbProductsById.size() < productIds.size()) {
                throw new PosValidationException("Salah satu produk tidak ditemukan atau sudah diarsipkan.");
            }

            List<ProductUnitEntity> dbUnits = ChunkedQuery.fetchInChunks(
                    productIds, db.productDao()::getUnitsForProducts);
            Map<String, ProductUnitEntity> dbUnitsById = new HashMap<>(dbUnits.size());
            for (ProductUnitEntity u : dbUnits) {
                dbUnitsById.put(u.unitId, u);
            }

            // Validasi setiap baris keranjang memakai product_units otoritatif DB & hitung ulang nominal
            List<ProductUnitEntity> resolvedUnits = new ArrayList<>(request.items.size());
            Map<String, Integer> requestedBaseByProduct = new LinkedHashMap<>();
            long finalSubtotal = 0L;

            for (CartItem item : request.items) {
                ProductEntity dbProd = dbProductsById.get(item.product.productId);
                ProductUnitEntity dbUnit = dbUnitsById.get(item.unit.unitId);
                if (dbProd == null || dbUnit == null || !dbProd.productId.equals(dbUnit.productId)) {
                    throw new PosValidationException(
                            "Satuan \"" + item.unit.unitName + "\" untuk produk " + item.product.name
                                    + " tidak valid atau telah berubah. Silakan muat ulang keranjang.");
                }
                if (dbUnit.conversionQty < 1 || dbUnit.unitPrice < 0) {
                    throw new PosValidationException(
                            "Konfigurasi satuan " + dbUnit.unitName + " pada database tidak valid.");
                }
                if (dbUnit.unitPrice != item.unit.unitPrice || dbUnit.conversionQty != item.unit.conversionQty) {
                    throw new PosValidationException(
                            "Harga atau isi konversi " + dbProd.name + " (" + dbUnit.unitName
                                    + ") telah diperbarui. Silakan muat ulang keranjang sebelum checkout.");
                }
                try {
                    long gross = Math.multiplyExact((long) item.qty, dbUnit.unitPrice);
                    if (item.itemDiscount < 0 || item.itemDiscount > gross) {
                        throw new PosValidationException(
                                "Diskon item " + dbProd.name + " tidak valid (maksimal "
                                        + CurrencyFormatter.formatRupiah(gross) + ").");
                    }
                    finalSubtotal = Math.addExact(finalSubtotal, gross - item.itemDiscount);

                    int baseUnits = UnitConverter.toBaseUnits(item.qty, dbUnit.conversionQty);
                    int prevRequested = requestedBaseByProduct.getOrDefault(dbProd.productId, 0);
                    requestedBaseByProduct.put(dbProd.productId, Math.addExact(prevRequested, baseUnits));
                } catch (ArithmeticException e) {
                    throw new PosValidationException(
                            "Jumlah atau nominal transaksi melebihi batas perhitungan aman.");
                }
                resolvedUnits.add(dbUnit);
            }

            if (request.orderDiscount > finalSubtotal) {
                throw new PosValidationException(
                        "Diskon nota (" + CurrencyFormatter.formatRupiah(request.orderDiscount)
                                + ") melebihi subtotal (" + CurrencyFormatter.formatRupiah(finalSubtotal) + ").");
            }

            final long totalAmount = finalSubtotal - request.orderDiscount;
            final long finalPaidAmount;
            final long changeAmount;

            if (PosConstants.PaymentMethod.TUNAI.equals(request.paymentMethod)) {
                if (request.paidAmount < totalAmount) {
                    throw new PosValidationException(
                            "Uang diterima (" + CurrencyFormatter.formatRupiah(request.paidAmount)
                                    + ") kurang dari total bayar (" + CurrencyFormatter.formatRupiah(totalAmount) + ").");
                }
                finalPaidAmount = request.paidAmount;
                changeAmount = finalPaidAmount - totalAmount;
            } else if (PosConstants.PaymentMethod.KASBON.equals(request.paymentMethod)) {
                if (totalAmount <= 0) {
                    throw new PosValidationException(
                            "Metode Kasbon memerlukan total tagihan lebih dari Rp0.");
                }
                String cleanName = request.customerName == null ? "" : request.customerName.trim();
                if (cleanName.length() < 2) {
                    throw new PosValidationException(
                            "Nama pelanggan wajib diisi untuk pembayaran Kasbon (min. 2 karakter).");
                }
                finalPaidAmount = 0L;
                changeAmount = 0L;
            } else {
                // TRANSFER / QRIS Statis Offline
                finalPaidAmount = totalAmount;
                changeAmount = 0L;
            }

            // 2. Verifikasi kecukupan stok aktual di DB (akumulasi per product_id lintas satuan)
            for (Map.Entry<String, Integer> entry : requestedBaseByProduct.entrySet()) {
                ProductEntity dbProd = dbProductsById.get(entry.getKey());
                if (dbProd == null) {
                    throw new PosValidationException("Salah satu produk tidak ditemukan.");
                }
                if (entry.getValue() > dbProd.stockQty) {
                    throw new PosValidationException(
                            "Stok " + dbProd.name + " tidak mencukupi (butuh " + entry.getValue()
                                    + " " + dbProd.baseUnit + ", tersedia " + dbProd.stockQty
                                    + " " + dbProd.baseUnit + ").");
                }
            }

            // 3. Generate nomor struk anti-bentrok & anti-overflow >9999 sesuai zona waktu lokal toko
            Instant nowUtc = timeProvider.nowUtc();
            String nowIso = TimeProvider.formatUtcIso8601(nowUtc);
            String invoiceNo = generateNextInvoiceNo(store.storeId, store.deviceCode, nowUtc);

            boolean isPro = PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String trxId = UuidGenerator.nextUuidV4();

            // 4. Insert header transactions (COMPLETED)
            TransactionEntity trx = new TransactionEntity(
                    trxId, store.storeId, invoiceNo, cashier.userId, nowIso,
                    finalSubtotal, totalAmount, finalPaidAmount, request.paymentMethod);
            trx.discountAmount = request.orderDiscount;
            trx.changeAmount = changeAmount;
            trx.status = PosConstants.TransactionStatus.COMPLETED;
            trx.syncStatus = syncStatus;
            trx.updatedAt = nowIso;
            db.transactionDao().insertTransaction(trx);

            if (isPro) {
                enqueueSync("transactions", trxId, PosConstants.SyncOperation.UPSERT, trx, nowIso);
            }

            // 5. Insert transaction_items (HPP Snapshot), potong stok, & catat audit log SALE
            List<TransactionItemEntity> savedItems = new ArrayList<>(request.items.size());
            List<StockPriceLogEntity> savedLogs = new ArrayList<>(request.items.size());
            Map<String, Integer> stockTracker = new HashMap<>();
            for (Map.Entry<String, ProductEntity> e : dbProductsById.entrySet()) {
                stockTracker.put(e.getKey(), e.getValue().stockQty);
            }

            for (int i = 0; i < request.items.size(); i++) {
                CartItem item = request.items.get(i);
                ProductUnitEntity dbUnit = resolvedUnits.get(i);
                ProductEntity dbProd = dbProductsById.get(item.product.productId);
                if (dbProd == null) continue;

                int baseDeducted;
                long unitCostSnapshot;
                long lineSubtotal;
                try {
                    baseDeducted = UnitConverter.toBaseUnits(item.qty, dbUnit.conversionQty);
                    unitCostSnapshot = UnitConverter.calculateUnitHpp(dbProd.costPrice, dbUnit.conversionQty);
                    lineSubtotal = UnitConverter.calculateLineSubtotal(
                            item.qty, dbUnit.unitPrice, item.itemDiscount);
                } catch (ArithmeticException e) {
                    throw new PosValidationException("Nilai HPP atau subtotal melebihi batas perhitungan aman.");
                }

                TransactionItemEntity itemEntity = new TransactionItemEntity(
                        UuidGenerator.nextUuidV4(),
                        trxId,
                        dbProd.productId,
                        dbProd.name,
                        dbUnit.unitName,
                        dbUnit.conversionQty,
                        item.qty,
                        dbUnit.unitPrice,
                        unitCostSnapshot,
                        item.itemDiscount,
                        lineSubtotal);
                savedItems.add(itemEntity);

                int oldStock = stockTracker.get(dbProd.productId);
                int newStock = oldStock - baseDeducted;
                stockTracker.put(dbProd.productId, newStock);

                db.productDao().updateStock(dbProd.productId, newStock, syncStatus, nowIso);
                dbProd.stockQty = newStock;
                dbProd.syncStatus = syncStatus;
                dbProd.updatedAt = nowIso;

                String logId = UuidGenerator.nextUuidV4();
                StockPriceLogEntity log = new StockPriceLogEntity(
                        logId, store.storeId, dbProd.productId, cashier.userId,
                        cashier.role, PosConstants.StockActionType.SALE);
                log.stockDelta = -baseDeducted;
                log.oldValue = oldStock;
                log.newValue = newStock;
                log.note = "Penjualan " + invoiceNo + " (" + item.qty + " " + dbUnit.unitName + ")";
                log.createdAt = nowIso;
                log.syncStatus = syncStatus;
                db.stockLogDao().insert(log);
                savedLogs.add(log);
            }
            db.transactionDao().insertItems(savedItems);

            if (isPro) {
                for (ProductEntity updatedProd : dbProductsById.values()) {
                    enqueueSync("products", updatedProd.productId, PosConstants.SyncOperation.UPSERT, updatedProd, nowIso);
                }
                for (TransactionItemEntity savedItem : savedItems) {
                    enqueueSync("transaction_items", savedItem.itemId, PosConstants.SyncOperation.UPSERT, savedItem, nowIso);
                }
                for (StockPriceLogEntity log : savedLogs) {
                    enqueueSync("stock_price_logs", log.logId, PosConstants.SyncOperation.DELTA, log, nowIso);
                }
            }

            // 6. Buat catatan kasbon bila metode KASBON
            KasbonRecordEntity savedKasbon = null;
            if (PosConstants.PaymentMethod.KASBON.equals(request.paymentMethod)) {
                String kasbonId = UuidGenerator.nextUuidV4();
                savedKasbon = new KasbonRecordEntity(
                        kasbonId, store.storeId, trxId, request.customerName.trim(), totalAmount);
                savedKasbon.customerPhone = normalizeOptional(request.customerPhone);
                savedKasbon.customerAddress = normalizeOptional(request.customerAddress);
                savedKasbon.paidDebt = 0L;
                savedKasbon.status = PosConstants.KasbonStatus.BELUM_LUNAS;
                savedKasbon.syncStatus = syncStatus;
                savedKasbon.updatedAt = nowIso;
                db.kasbonDao().insertRecord(savedKasbon);

                if (isPro) {
                    enqueueSync("kasbon_records", kasbonId, PosConstants.SyncOperation.UPSERT, savedKasbon, nowIso);
                }
            }

            return new CheckoutReceipt(trx, savedItems, store, cashier.fullName, savedKasbon);
        });
    }

    /** Menghitung laba historis 1 transaksi COMPLETED berdasarkan HPP snapshot (TC-04). */
    @NonNull
    public TransactionProfitSummary calculateTransactionProfit(@NonNull String trxId) {
        return db.runInTransaction(() -> {
            TransactionEntity trx = db.transactionDao().getById(trxId);
            if (trx == null || !PosConstants.TransactionStatus.COMPLETED.equals(trx.status)) {
                return new TransactionProfitSummary(trxId, 0L, 0L, 0L, 0L);
            }
            List<TransactionItemEntity> items = db.transactionDao().getItemsForTransaction(trxId);
            long gross = 0L;
            long itemDisc = 0L;
            long hpp = 0L;
            for (TransactionItemEntity item : items) {
                gross = Math.addExact(gross, Math.multiplyExact((long) item.qty, item.sellPriceSnapshot));
                itemDisc = Math.addExact(itemDisc, item.itemDiscount);
                hpp = Math.addExact(hpp, Math.multiplyExact((long) item.qty, item.costPriceSnapshot));
            }
            long totalDisc = Math.addExact(itemDisc, trx.discountAmount);
            return new TransactionProfitSummary(trxId, gross, totalDisc, hpp, gross - totalDisc - hpp);
        });
    }

    @NonNull
    private String generateNextInvoiceNo(
            @NonNull String storeId,
            @NonNull String deviceCode,
            @NonNull Instant dateUtc) {
        String cleanCode = CurrencyFormatter.sanitizeDeviceCode(deviceCode);
        ZonedDateTime zdt = dateUtc.atZone(zoneId);
        String prefix = String.format(
                Locale.ROOT, "NATA-%s-%02d%02d%02d-",
                cleanCode, zdt.getYear() % 100, zdt.getMonthValue(), zdt.getDayOfMonth());
        String prefixEnd = prefix.substring(0, prefix.length() - 1)
                + (char) (prefix.charAt(prefix.length() - 1) + 1);

        String lastInvoice = db.transactionDao().findLastInvoiceNoInRange(storeId, prefix, prefixEnd);
        int nextSeq = 1;
        if (lastInvoice != null && lastInvoice.startsWith(prefix) && lastInvoice.length() > prefix.length()) {
            try {
                int parsed = Integer.parseInt(lastInvoice.substring(prefix.length()));
                if (parsed >= 1) {
                    nextSeq = Math.addExact(parsed, 1);
                }
            } catch (NumberFormatException ignored) {
                // Fallback aman bila ada nomor struk lama berakhiran non-numerik
                int maxSeq = 0;
                for (String existing : db.transactionDao().findInvoiceNosInRange(storeId, prefix, prefixEnd)) {
                    if (existing.startsWith(prefix) && existing.length() > prefix.length()) {
                        try {
                            int val = Integer.parseInt(existing.substring(prefix.length()));
                            if (val > maxSeq) maxSeq = val;
                        } catch (NumberFormatException ignored2) {
                            // abaikan sufiks non-numerik
                        }
                    }
                }
                nextSeq = Math.addExact(maxSeq, 1);
            }
        }
        return CurrencyFormatter.generateInvoiceNo(cleanCode, dateUtc, zoneId, nextSeq);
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

    @Nullable
    private static String normalizeOptional(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        return raw.trim();
    }
}
