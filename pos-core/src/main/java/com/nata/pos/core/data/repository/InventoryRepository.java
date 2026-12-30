package com.nata.pos.core.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.SyncQueueEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.domain.UnauthorizedRoleException;
import com.nata.pos.core.util.ChunkedQuery;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.TimeProvider;
import com.nata.pos.core.util.UnitConverter;
import com.nata.pos.core.util.UuidGenerator;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Repository Manajemen Barang, Multi-Satuan, Stok Masuk, Retur Barang, Daftar Kulakan,
 * Soft-Delete ({@code is_archived}), dan Audit Log Penuh ({@code BR-02}) untuk Master & Kasir.
 */
public class InventoryRepository {
    private final PosDatabase db;
    private final TimeProvider timeProvider;
    private final Gson gson = new Gson();

    public InventoryRepository(@NonNull PosDatabase db) {
        this(db, TimeProvider.system());
    }

    public InventoryRepository(@NonNull PosDatabase db, @NonNull TimeProvider timeProvider) {
        this.db = db;
        this.timeProvider = timeProvider;
    }

    public enum ReturnReason {
        DAMAGED("Barang Rusak"),
        EXPIRED("Kedaluwarsa"),
        SUPPLIER("Ke Supplier");

        public final String label;

        ReturnReason(String label) {
            this.label = label;
        }
    }

    public enum ExpiryStatus {
        NONE, SAFE, NEAR_EXPIRY, EXPIRED
    }

    public static final class ProductUnitDraft {
        @Nullable public final String unitId;
        @NonNull public final String unitName;
        public final int conversionQty;
        public final long unitPrice;

        public ProductUnitDraft(
                @Nullable String unitId,
                @NonNull String unitName,
                int conversionQty,
                long unitPrice) {
            this.unitId = unitId;
            this.unitName = unitName;
            this.conversionQty = conversionQty;
            this.unitPrice = unitPrice;
        }
    }

    public static final class SaveProductInput {
        @NonNull public final String storeId;
        @NonNull public final String actorUserId;
        @NonNull public final String actorRole;
        @Nullable public final String productId;
        @NonNull public final String name;
        @Nullable public final String barcode;
        @NonNull public final String category;
        @NonNull public final String baseUnit;
        public final long costPrice;
        public final long sellPrice;
        public final int stockQty;
        public final int minStock;
        @Nullable public final String expiredDate;
        @NonNull public final List<ProductUnitDraft> extraUnits;
        @Nullable public final String photoPath;
        public final boolean updatePhoto;

        public SaveProductInput(
                @NonNull String storeId,
                @NonNull String actorUserId,
                @NonNull String actorRole,
                @Nullable String productId,
                @NonNull String name,
                @Nullable String barcode,
                @NonNull String category,
                @NonNull String baseUnit,
                long costPrice,
                long sellPrice,
                int stockQty,
                int minStock,
                @Nullable String expiredDate,
                @Nullable List<ProductUnitDraft> extraUnits) {
            this(storeId, actorUserId, actorRole, productId, name, barcode, category, baseUnit,
                    costPrice, sellPrice, stockQty, minStock, expiredDate, extraUnits, null, false);
        }

        public SaveProductInput(
                @NonNull String storeId,
                @NonNull String actorUserId,
                @NonNull String actorRole,
                @Nullable String productId,
                @NonNull String name,
                @Nullable String barcode,
                @NonNull String category,
                @NonNull String baseUnit,
                long costPrice,
                long sellPrice,
                int stockQty,
                int minStock,
                @Nullable String expiredDate,
                @Nullable List<ProductUnitDraft> extraUnits,
                @Nullable String photoPath) {
            this(storeId, actorUserId, actorRole, productId, name, barcode, category, baseUnit,
                    costPrice, sellPrice, stockQty, minStock, expiredDate, extraUnits, photoPath, true);
        }

        private SaveProductInput(
                @NonNull String storeId,
                @NonNull String actorUserId,
                @NonNull String actorRole,
                @Nullable String productId,
                @NonNull String name,
                @Nullable String barcode,
                @NonNull String category,
                @NonNull String baseUnit,
                long costPrice,
                long sellPrice,
                int stockQty,
                int minStock,
                @Nullable String expiredDate,
                @Nullable List<ProductUnitDraft> extraUnits,
                @Nullable String photoPath,
                boolean updatePhoto) {
            this.storeId = storeId;
            this.actorUserId = actorUserId;
            this.actorRole = actorRole;
            this.productId = productId;
            this.name = name;
            this.barcode = barcode;
            this.category = category;
            this.baseUnit = baseUnit;
            this.costPrice = costPrice;
            this.sellPrice = sellPrice;
            this.stockQty = stockQty;
            this.minStock = minStock;
            this.expiredDate = expiredDate;
            this.extraUnits = extraUnits == null ? Collections.emptyList() : extraUnits;
            this.photoPath = photoPath;
            this.updatePhoto = updatePhoto;
        }
    }

    public static final class KulakanRestockItem {
        @NonNull public final String productId;
        public final int qtyToAdd;

        public KulakanRestockItem(@NonNull String productId, int qtyToAdd) {
            this.productId = productId;
            this.qtyToAdd = qtyToAdd;
        }
    }

    @NonNull
    public static ExpiryStatus evaluateExpiry(
            @Nullable String expiredDateIso,
            @Nullable LocalDate referenceDate,
            int warningDays) {
        if (expiredDateIso == null || expiredDateIso.trim().isEmpty()) {
            return ExpiryStatus.NONE;
        }
        LocalDate expDay;
        try {
            expDay = LocalDate.parse(expiredDateIso.trim());
        } catch (Exception e) {
            return ExpiryStatus.NONE;
        }
        LocalDate today = referenceDate != null ? referenceDate : LocalDate.now();
        long diffDays = ChronoUnit.DAYS.between(today, expDay);
        if (diffDays <= 0) return ExpiryStatus.EXPIRED;
        if (diffDays <= warningDays) return ExpiryStatus.NEAR_EXPIRY;
        return ExpiryStatus.SAFE;
    }

    public static int suggestKulakanQty(@NonNull ProductEntity product) {
        long target = product.minStock > 0 ? (long) product.minStock * 2L : 10L;
        long needed = target - (long) product.stockQty;
        if (needed >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (needed >= 5L) return (int) needed;
        return needed > 0L ? (int) needed : 5;
    }

    /** Tambah atau Edit barang lengkap dengan multi-satuan & audit log BR-02 dalam 1 transaksi ACID. */
    @NonNull
    public ProductWithUnits saveProduct(@NonNull SaveProductInput input) {
        String cleanName = input.name.trim();
        String cleanBaseUnit = input.baseUnit.trim();
        String cleanCategory = input.category.trim().isEmpty() ? "Umum" : input.category.trim();
        String cleanBarcode = (input.barcode == null || input.barcode.trim().isEmpty())
                ? null : input.barcode.trim();
        String cleanExpired = (input.expiredDate == null || input.expiredDate.trim().isEmpty())
                ? null : input.expiredDate.trim();
        String cleanPhotoPath = (input.photoPath == null || input.photoPath.trim().isEmpty())
                ? null : input.photoPath.trim();

        if (cleanName.length() < 2) {
            throw new PosValidationException("Nama barang minimal 2 karakter.");
        }
        if (cleanBaseUnit.isEmpty()) {
            throw new PosValidationException("Satuan dasar wajib diisi.");
        }
        if (input.costPrice < 0 || input.sellPrice < 0) {
            throw new PosValidationException("Harga beli (HPP) dan harga jual tidak boleh negatif.");
        }
        if (input.stockQty < 0 || input.minStock < 0) {
            throw new PosValidationException("Stok dan batas minimal stok tidak boleh negatif.");
        }
        if (cleanExpired != null) {
            try {
                LocalDate.parse(cleanExpired);
            } catch (Exception e) {
                throw new PosValidationException("Format tanggal kedaluwarsa tidak valid (gunakan YYYY-MM-DD).");
            }
        }
        Set<String> seenUnitNames = new HashSet<>();
        seenUnitNames.add(cleanBaseUnit.toLowerCase(Locale.ROOT));
        Set<Integer> seenConversions = new HashSet<>();
        seenConversions.add(1);
        for (ProductUnitDraft unit : input.extraUnits) {
            String cleanUnitName = unit.unitName.trim();
            if (cleanUnitName.isEmpty()) {
                throw new PosValidationException("Nama satuan tambahan tidak boleh kosong.");
            }
            if (!seenUnitNames.add(cleanUnitName.toLowerCase(Locale.ROOT))) {
                throw new PosValidationException(
                        "Nama satuan \"" + cleanUnitName + "\" duplikat dengan satuan lain pada produk ini.");
            }
            if (unit.conversionQty < 2) {
                throw new PosValidationException(
                        "Isi konversi untuk satuan \"" + cleanUnitName + "\" minimal 2 " + cleanBaseUnit + ".");
            }
            if (!seenConversions.add(unit.conversionQty)) {
                throw new PosValidationException(
                        "Isi konversi (" + unit.conversionQty + " " + cleanBaseUnit
                                + ") duplikat dengan satuan lain pada produk ini.");
            }
            if (unit.unitPrice < 0) {
                throw new PosValidationException(
                        "Harga jual satuan \"" + cleanUnitName + "\" tidak boleh negatif.");
            }
        }

        return db.runInTransaction(() -> {
            StoreEntity store = db.storeDao().getById(input.storeId);
            if (store == null) {
                throw new PosValidationException("Data toko tidak ditemukan.");
            }
            UserEntity actor = requireActiveActor(input.storeId, input.actorUserId, input.actorRole);
            boolean isPro = PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String nowIso = timeProvider.nowUtcIso8601();

            if (cleanBarcode != null) {
                ProductEntity dup = db.productDao().findByBarcode(input.storeId, cleanBarcode);
                if (dup != null && !dup.productId.equals(input.productId)) {
                    throw new PosValidationException(
                            "Barcode \"" + cleanBarcode + "\" sudah dipakai oleh \"" + dup.name + "\".");
                }
            }

            if (input.productId == null) {
                String productId = UuidGenerator.nextUuidV4();
                ProductEntity entity = new ProductEntity(
                        productId, input.storeId, cleanName, input.costPrice, input.sellPrice);
                entity.barcode = cleanBarcode;
                entity.category = cleanCategory;
                entity.baseUnit = cleanBaseUnit;
                entity.stockQty = input.stockQty;
                entity.minStock = input.minStock;
                entity.expiredDate = cleanExpired;
                entity.photoPath = cleanPhotoPath;
                entity.syncStatus = syncStatus;
                entity.updatedAt = nowIso;
                db.productDao().insertProduct(entity);

                if (isPro) {
                    enqueueSync("products", productId, PosConstants.SyncOperation.UPSERT, entity, nowIso);
                }

                replaceUnits(productId, cleanBaseUnit, input.sellPrice, input.extraUnits, Collections.emptyList(), nowIso, isPro);

                if (input.stockQty > 0) {
                    insertAuditLog(
                            input.storeId, productId, actor.userId, actor.role,
                            PosConstants.StockActionType.RESTOCK, input.stockQty, 0L, input.stockQty,
                            "Stok awal tambah barang \"" + cleanName + "\"", nowIso, syncStatus, isPro);
                }
                return requireProductWithUnits(productId);
            }

            ProductEntity existing = db.productDao().getProductByIdAndStore(input.productId, input.storeId);
            if (existing == null) {
                throw new PosValidationException("Produk tidak ditemukan.");
            }

            List<ProductUnitEntity> previousUnits = db.productDao().getUnitsForProduct(existing.productId);
            String extraUnitPriceDiff = describeExtraUnitChanges(previousUnits, input.extraUnits);

            long oldSell = existing.sellPrice;
            long oldCost = existing.costPrice;
            int oldStock = existing.stockQty;

            existing.barcode = cleanBarcode;
            existing.name = cleanName;
            existing.category = cleanCategory;
            existing.baseUnit = cleanBaseUnit;
            existing.costPrice = input.costPrice;
            existing.sellPrice = input.sellPrice;
            existing.stockQty = input.stockQty;
            existing.minStock = input.minStock;
            existing.expiredDate = cleanExpired;
            if (input.updatePhoto) {
                existing.photoPath = cleanPhotoPath;
            }
            existing.syncStatus = syncStatus;
            existing.updatedAt = nowIso;
            db.productDao().updateProduct(existing);

            if (isPro) {
                enqueueSync("products", existing.productId, PosConstants.SyncOperation.UPSERT, existing, nowIso);
            }

            replaceUnits(existing.productId, cleanBaseUnit, input.sellPrice, input.extraUnits, previousUnits, nowIso, isPro);

            // WAJIB BR-02: Catat seluruh perubahan harga (eceran, grosir/multi-satuan, HPP) & stok oleh Master maupun Kasir
            if (oldSell != input.sellPrice) {
                String sellNote = "Ubah harga jual: " + CurrencyFormatter.formatRupiah(oldSell)
                        + " -> " + CurrencyFormatter.formatRupiah(input.sellPrice);
                if (!extraUnitPriceDiff.isEmpty()) {
                    sellNote += " (" + extraUnitPriceDiff + ")";
                }
                insertAuditLog(
                        input.storeId, existing.productId, actor.userId, actor.role,
                        PosConstants.StockActionType.PRICE_UPDATE, 0, oldSell, input.sellPrice,
                        sellNote,
                        nowIso, syncStatus, isPro);
            } else if (!extraUnitPriceDiff.isEmpty()) {
                insertAuditLog(
                        input.storeId, existing.productId, actor.userId, actor.role,
                        PosConstants.StockActionType.PRICE_UPDATE, 0, oldSell, input.sellPrice,
                        "Ubah satuan grosir: " + extraUnitPriceDiff,
                        nowIso, syncStatus, isPro);
            }
            if (oldCost != input.costPrice) {
                insertAuditLog(
                        input.storeId, existing.productId, actor.userId, actor.role,
                        PosConstants.StockActionType.PRICE_UPDATE, 0, oldCost, input.costPrice,
                        "Ubah harga modal/HPP: " + CurrencyFormatter.formatRupiah(oldCost)
                                + " -> " + CurrencyFormatter.formatRupiah(input.costPrice),
                        nowIso, syncStatus, isPro);
            }
            if (oldStock != input.stockQty) {
                int delta = input.stockQty - oldStock;
                insertAuditLog(
                        input.storeId, existing.productId, actor.userId, actor.role,
                        delta >= 0 ? PosConstants.StockActionType.RESTOCK : PosConstants.StockActionType.RETUR,
                        delta, oldStock, input.stockQty,
                        "Penyesuaian stok manual (" + delta + " " + cleanBaseUnit + ")",
                        nowIso, syncStatus, isPro);
            }
            return requireProductWithUnits(existing.productId);
        });
    }

    /** Mencatat Stok Masuk (satuan dasar atau grosir) + audit log RESTOCK secara ACID. */
    @NonNull
    public ProductEntity recordStockIn(
            @NonNull String storeId,
            @NonNull String productId,
            int qty,
            int conversionQty,
            @Nullable String unitName,
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @Nullable String note) {
        if (qty < 1) throw new PosValidationException("Jumlah stok masuk minimal 1.");
        if (conversionQty < 1) throw new PosValidationException("Konversi satuan minimal 1.");

        return db.runInTransaction(() -> {
            StoreEntity store = db.storeDao().getById(storeId);
            UserEntity actor = requireActiveActor(storeId, actorUserId, actorRole);
            ProductEntity product = db.productDao().getProductByIdAndStore(productId, storeId);
            if (store == null || product == null || product.isArchived) {
                throw new PosValidationException("Produk aktif tidak ditemukan.");
            }
            int addedBase;
            int oldStock = product.stockQty;
            int newStock;
            try {
                addedBase = UnitConverter.toBaseUnits(qty, conversionQty);
                newStock = Math.addExact(oldStock, addedBase);
            } catch (ArithmeticException e) {
                throw new PosValidationException("Jumlah stok masuk melebihi batas maksimum stok.");
            }
            boolean isPro = PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String nowIso = timeProvider.nowUtcIso8601();
            String labelUnit = (unitName == null || unitName.trim().isEmpty()) ? product.baseUnit : unitName;
            String cleanNote = (note == null || note.trim().isEmpty())
                    ? "Stok masuk +" + qty + " " + labelUnit + " (+" + addedBase + " " + product.baseUnit + ")"
                    : "Stok masuk +" + qty + " " + labelUnit + " · " + note.trim();

            db.productDao().updateStock(product.productId, newStock, syncStatus, nowIso);
            insertAuditLog(
                    storeId, product.productId, actor.userId, actor.role,
                    PosConstants.StockActionType.RESTOCK, addedBase, oldStock, newStock,
                    cleanNote, nowIso, syncStatus, isPro);

            ProductEntity refreshed = db.productDao().getProductById(product.productId);
            if (refreshed == null) throw new IllegalStateException("Produk hilang pasca update");
            if (isPro) {
                enqueueSync("products", refreshed.productId, PosConstants.SyncOperation.UPSERT, refreshed, nowIso);
            }
            return refreshed;
        });
    }

    /** Mencatat Retur Barang dengan validasi stok cukup + audit log RETUR secara ACID. */
    @NonNull
    public ProductEntity recordStockReturn(
            @NonNull String storeId,
            @NonNull String productId,
            int qty,
            int conversionQty,
            @Nullable String unitName,
            @NonNull ReturnReason reason,
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @Nullable String note) {
        if (qty < 1) throw new PosValidationException("Jumlah retur minimal 1.");
        if (conversionQty < 1) throw new PosValidationException("Konversi satuan minimal 1.");

        return db.runInTransaction(() -> {
            StoreEntity store = db.storeDao().getById(storeId);
            UserEntity actor = requireActiveActor(storeId, actorUserId, actorRole);
            ProductEntity product = db.productDao().getProductByIdAndStore(productId, storeId);
            if (store == null || product == null || product.isArchived) {
                throw new PosValidationException("Produk aktif tidak ditemukan.");
            }
            int deductedBase;
            try {
                deductedBase = UnitConverter.toBaseUnits(qty, conversionQty);
            } catch (ArithmeticException e) {
                throw new PosValidationException("Jumlah retur melebihi batas perhitungan stok.");
            }
            if (deductedBase > product.stockQty) {
                throw new PosValidationException(
                        "Jumlah retur (" + deductedBase + " " + product.baseUnit
                                + ") melebihi stok tersedia (" + product.stockQty + " " + product.baseUnit + ").");
            }
            int oldStock = product.stockQty;
            int newStock = oldStock - deductedBase;
            boolean isPro = PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String nowIso = timeProvider.nowUtcIso8601();
            String labelUnit = (unitName == null || unitName.trim().isEmpty()) ? product.baseUnit : unitName;
            String detail = note == null ? "" : note.trim();
            String fullNote = detail.isEmpty()
                    ? "[" + reason.label + "] Retur " + qty + " " + labelUnit + " (-" + deductedBase + " " + product.baseUnit + ")"
                    : "[" + reason.label + "] " + detail + " (" + qty + " " + labelUnit + ")";

            db.productDao().updateStock(product.productId, newStock, syncStatus, nowIso);
            insertAuditLog(
                    storeId, product.productId, actor.userId, actor.role,
                    PosConstants.StockActionType.RETUR, -deductedBase, oldStock, newStock,
                    fullNote, nowIso, syncStatus, isPro);

            ProductEntity refreshed = db.productDao().getProductById(product.productId);
            if (refreshed == null) throw new IllegalStateException("Produk hilang pasca update");
            if (isPro) {
                enqueueSync("products", refreshed.productId, PosConstants.SyncOperation.UPSERT, refreshed, nowIso);
            }
            return refreshed;
        });
    }

    /** Mencatat Stok Masuk massal dari Daftar Kulakan dalam 1 transaksi ACID (anti N+1 & agregasi duplikat). */
    public int recordBulkRestockFromKulakan(
            @NonNull String storeId,
            @NonNull List<KulakanRestockItem> items,
            @NonNull String actorUserId,
            @NonNull String actorRole) {
        Map<String, Integer> qtyByProductId = new LinkedHashMap<>();
        for (KulakanRestockItem item : items) {
            if (item == null) continue;
            if (item.qtyToAdd < 0) {
                throw new PosValidationException("Jumlah stok masuk kulakan tidak boleh negatif.");
            }
            if (item.qtyToAdd == 0) continue;
            try {
                int prev = qtyByProductId.getOrDefault(item.productId, 0);
                qtyByProductId.put(item.productId, Math.addExact(prev, item.qtyToAdd));
            } catch (ArithmeticException e) {
                throw new PosValidationException("Total jumlah kulakan melebihi batas maksimum stok.");
            }
        }
        if (qtyByProductId.isEmpty()) {
            throw new PosValidationException("Pilih minimal 1 barang kulakan dengan jumlah >= 1.");
        }

        return db.runInTransaction(() -> {
            StoreEntity store = db.storeDao().getById(storeId);
            if (store == null) throw new PosValidationException("Data toko tidak ditemukan.");
            UserEntity actor = requireActiveActor(storeId, actorUserId, actorRole);
            boolean isPro = PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String nowIso = timeProvider.nowUtcIso8601();

            List<ProductEntity> fetched = ChunkedQuery.fetchInChunks(
                    qtyByProductId.keySet(), db.productDao()::getProductsByIds);
            Map<String, ProductEntity> productsById = new HashMap<>(fetched.size());
            for (ProductEntity p : fetched) {
                if (storeId.equals(p.storeId) && !p.isArchived) {
                    productsById.put(p.productId, p);
                }
            }

            int updatedCount = 0;
            for (Map.Entry<String, Integer> entry : qtyByProductId.entrySet()) {
                ProductEntity product = productsById.get(entry.getKey());
                if (product == null) continue;
                int qtyToAdd = entry.getValue();

                int oldStock = product.stockQty;
                int newStock;
                try {
                    newStock = Math.addExact(oldStock, qtyToAdd);
                } catch (ArithmeticException e) {
                    throw new PosValidationException(
                            "Stok \"" + product.name + "\" melebihi batas maksimum setelah kulakan.");
                }
                db.productDao().updateStock(product.productId, newStock, syncStatus, nowIso);
                product.stockQty = newStock;
                product.syncStatus = syncStatus;
                product.updatedAt = nowIso;
                if (isPro) {
                    enqueueSync("products", product.productId, PosConstants.SyncOperation.UPSERT, product, nowIso);
                }
                insertAuditLog(
                        storeId, product.productId, actor.userId, actor.role,
                        PosConstants.StockActionType.RESTOCK, qtyToAdd, oldStock, newStock,
                        "Stok masuk massal dari Daftar Kulakan (+" + qtyToAdd + " " + product.baseUnit + ")",
                        nowIso, syncStatus, isPro);
                updatedCount++;
            }
            if (updatedCount == 0) {
                throw new PosValidationException("Pilih minimal 1 barang kulakan dengan jumlah >= 1.");
            }
            return updatedCount;
        });
    }

    /** Soft-delete produk (otomatis terhapus dari FTS4 via trigger, riwayat transaksi tetap utuh). */
    public void archiveProduct(@NonNull String storeId, @NonNull String productId) {
        db.runInTransaction(() -> {
            ProductEntity existing = db.productDao().getProductByIdAndStore(productId, storeId);
            if (existing == null || existing.isArchived) {
                return;
            }
            StoreEntity store = db.storeDao().getById(storeId);
            boolean isPro = store != null && PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String nowIso = timeProvider.nowUtcIso8601();
            db.productDao().archiveProduct(storeId, productId, syncStatus, nowIso);
            if (isPro) {
                ProductEntity archived = db.productDao().getProductByIdAndStore(productId, storeId);
                if (archived != null) {
                    enqueueSync("products", archived.productId, PosConstants.SyncOperation.UPSERT, archived, nowIso);
                }
            }
        });
    }

    /** Memulihkan produk arsip dengan validasi bentrok barcode aktif (mencegah crash UNIQUE SQLite). */
    public void restoreProduct(@NonNull String storeId, @NonNull String productId) {
        db.runInTransaction(() -> {
            ProductEntity product = db.productDao().getProductByIdAndStore(productId, storeId);
            if (product == null) {
                throw new PosValidationException("Produk tidak ditemukan.");
            }
            if (!product.isArchived) {
                return;
            }
            if (product.barcode != null && !product.barcode.trim().isEmpty()) {
                ProductEntity conflict = db.productDao().findByBarcode(storeId, product.barcode);
                if (conflict != null && !conflict.productId.equals(product.productId)) {
                    throw new PosValidationException(
                            "Produk \"" + product.name + "\" tidak dapat dipulihkan karena barcode \""
                                    + product.barcode + "\" sedang dipakai oleh produk aktif \"" + conflict.name + "\".");
                }
            }
            StoreEntity store = db.storeDao().getById(storeId);
            boolean isPro = store != null && PosConstants.PlanType.PRO.equals(store.planType);
            String syncStatus = isPro ? PosConstants.SyncStatus.PENDING : PosConstants.SyncStatus.SYNCED;
            String nowIso = timeProvider.nowUtcIso8601();
            db.productDao().restoreProduct(storeId, productId, syncStatus, nowIso);
            if (isPro) {
                ProductEntity restored = db.productDao().getProductByIdAndStore(productId, storeId);
                if (restored != null) {
                    enqueueSync("products", restored.productId, PosConstants.SyncOperation.UPSERT, restored, nowIso);
                }
            }
        });
    }

    private void replaceUnits(
            @NonNull String productId,
            @NonNull String baseUnitName,
            long baseSellPrice,
            @NonNull List<ProductUnitDraft> extraUnits,
            @NonNull List<ProductUnitEntity> previousUnits,
            @NonNull String nowIso,
            boolean isPro) {
        String preservedBaseId = null;
        Set<String> existingProductUnitIds = new HashSet<>();
        for (ProductUnitEntity prev : previousUnits) {
            existingProductUnitIds.add(prev.unitId);
            if (prev.isBase && preservedBaseId == null) {
                preservedBaseId = prev.unitId;
            }
        }
        String baseId = preservedBaseId != null ? preservedBaseId : UuidGenerator.nextUuidV4();

        db.productDao().deleteUnitsForProduct(productId);
        Set<String> usedIds = new HashSet<>();
        usedIds.add(baseId);

        ProductUnitEntity base = new ProductUnitEntity(
                baseId, productId, baseUnitName, 1, baseSellPrice, true);
        base.updatedAt = nowIso;
        db.productDao().insertUnit(base);
        if (isPro) {
            enqueueSync("product_units", base.unitId, PosConstants.SyncOperation.UPSERT, base, nowIso);
        }

        for (ProductUnitDraft extra : extraUnits) {
            String candidateId = extra.unitId == null ? "" : extra.unitId.trim();
            // Hanya pakai ulang unitId jika benar milik produk ini & belum dipakai baris lain (cegah UNIQUE crash)
            String unitId = (!candidateId.isEmpty()
                    && existingProductUnitIds.contains(candidateId)
                    && !usedIds.contains(candidateId))
                    ? candidateId
                    : UuidGenerator.nextUuidV4();
            usedIds.add(unitId);

            ProductUnitEntity u = new ProductUnitEntity(
                    unitId, productId, extra.unitName.trim(), extra.conversionQty, extra.unitPrice, false);
            u.updatedAt = nowIso;
            db.productDao().insertUnit(u);
            if (isPro) {
                enqueueSync("product_units", u.unitId, PosConstants.SyncOperation.UPSERT, u, nowIso);
            }
        }
    }

    @NonNull
    private static String describeExtraUnitChanges(
            @NonNull List<ProductUnitEntity> oldUnits,
            @NonNull List<ProductUnitDraft> newExtraUnits) {
        Map<String, ProductUnitEntity> oldByKey = new LinkedHashMap<>();
        for (ProductUnitEntity u : oldUnits) {
            if (!u.isBase) {
                oldByKey.put(u.unitName.trim().toLowerCase(Locale.ROOT), u);
            }
        }
        StringBuilder sb = new StringBuilder();
        Set<String> seenKeys = new HashSet<>();
        for (ProductUnitDraft draft : newExtraUnits) {
            String key = draft.unitName.trim().toLowerCase(Locale.ROOT);
            seenKeys.add(key);
            ProductUnitEntity prev = oldByKey.get(key);
            if (prev == null) {
                appendDiff(sb, "+" + draft.unitName.trim() + " x" + draft.conversionQty + " "
                        + CurrencyFormatter.formatRupiah(draft.unitPrice));
            } else if (prev.unitPrice != draft.unitPrice || prev.conversionQty != draft.conversionQty) {
                appendDiff(sb, draft.unitName.trim() + ": "
                        + CurrencyFormatter.formatRupiah(prev.unitPrice) + " (x" + prev.conversionQty + ") -> "
                        + CurrencyFormatter.formatRupiah(draft.unitPrice) + " (x" + draft.conversionQty + ")");
            }
        }
        for (Map.Entry<String, ProductUnitEntity> entry : oldByKey.entrySet()) {
            if (!seenKeys.contains(entry.getKey())) {
                appendDiff(sb, "-" + entry.getValue().unitName);
            }
        }
        return sb.toString();
    }

    private static void appendDiff(@NonNull StringBuilder sb, @NonNull String part) {
        if (sb.length() > 0) sb.append(", ");
        sb.append(part);
    }

    private void insertAuditLog(
            @NonNull String storeId,
            @NonNull String productId,
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String actionType,
            int stockDelta,
            long oldValue,
            long newValue,
            @NonNull String note,
            @NonNull String nowIso,
            @NonNull String syncStatus,
            boolean isPro) {
        String logId = UuidGenerator.nextUuidV4();
        StockPriceLogEntity log = new StockPriceLogEntity(
                logId, storeId, productId, actorUserId, actorRole, actionType);
        log.stockDelta = stockDelta;
        log.oldValue = oldValue;
        log.newValue = newValue;
        log.note = note;
        log.createdAt = nowIso;
        log.syncStatus = syncStatus;
        db.stockLogDao().insert(log);
        if (isPro) {
            enqueueSync("stock_price_logs", logId, PosConstants.SyncOperation.DELTA, log, nowIso);
        }
    }

    @NonNull
    private UserEntity requireActiveActor(
            @NonNull String storeId,
            @NonNull String actorUserId,
            @NonNull String actorRole) {
        UserEntity actor = db.userDao().getById(actorUserId);
        if (actor == null || !actor.isActive || !storeId.equals(actor.storeId)) {
            throw new PosValidationException("Akun pengguna aktif tidak ditemukan pada toko ini.");
        }
        if (!actor.role.equals(actorRole)) {
            throw new UnauthorizedRoleException("Role pengguna tidak sesuai dengan data akun di database.");
        }
        return actor;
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

    @NonNull
    private ProductWithUnits requireProductWithUnits(@NonNull String productId) {
        ProductWithUnits pw = db.productDao().getProductWithUnits(productId);
        if (pw == null) throw new IllegalStateException("Produk gagal dimuat setelah disimpan");
        return pw;
    }
}
