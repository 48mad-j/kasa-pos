package com.nata.pos.core.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.KasbonPaymentEntity;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.SyncQueueEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.repository.AuthRepository;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.util.ChunkedQuery;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.PinHasher;
import com.nata.pos.core.util.TimeProvider;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Layanan Ekspor, Validasi, Restore, dan Reset Database Lokal JSON (khusus Role Master).
 *
 * <p>Menerapkan validasi keras {@code schema_version}, integritas akun Master aktif,
 * konfirmasi PIN Master 4 digit (dengan lockout 5x salah / 30 detik), serta restore
 * 10 tabel dalam 1 blok transaksi ACID (hapus child -&gt; parent, insert massal parent -&gt; child
 * agar trigger FTS4 otomatis mengindeks).
 */
public class LocalBackupService {
    public static final int MIN_SUPPORTED_SCHEMA_VERSION = 1;

    private final PosDatabase db;
    private final TimeProvider timeProvider;
    private final AuthRepository authRepository;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    public LocalBackupService(@NonNull PosDatabase db) {
        this(db, TimeProvider.system());
    }

    public LocalBackupService(@NonNull PosDatabase db, @NonNull TimeProvider timeProvider) {
        this.db = db;
        this.timeProvider = timeProvider;
        this.authRepository = new AuthRepository(db, timeProvider);
    }

    public static class BackupException extends RuntimeException {
        public BackupException(@NonNull String message) {
            super(message);
        }
    }

    public static final class BackupValidationSummary {
        @NonNull public final String storeId;
        @NonNull public final String storeName;
        public final int schemaVersion;
        @NonNull public final String exportedAt;
        public final int userCount;
        public final int productCount;
        public final int transactionCount;
        public final int kasbonCount;

        public BackupValidationSummary(
                @NonNull String storeId,
                @NonNull String storeName,
                int schemaVersion,
                @NonNull String exportedAt,
                int userCount,
                int productCount,
                int transactionCount,
                int kasbonCount) {
            this.storeId = storeId;
            this.storeName = storeName;
            this.schemaVersion = schemaVersion;
            this.exportedAt = exportedAt;
            this.userCount = userCount;
            this.productCount = productCount;
            this.transactionCount = transactionCount;
            this.kasbonCount = kasbonCount;
        }
    }

    public static final class BackupRestoreResult {
        @NonNull public final StoreEntity store;
        @NonNull public final UserEntity masterUser;
        @NonNull public final BackupValidationSummary summary;

        public BackupRestoreResult(
                @NonNull StoreEntity store,
                @NonNull UserEntity masterUser,
                @NonNull BackupValidationSummary summary) {
            this.store = store;
            this.masterUser = masterUser;
            this.summary = summary;
        }
    }

    /** Mengekspor 10 tabel operasional toko secara snapshot ACID dengan verifikasi Master di DB. */
    @NonNull
    public String exportBackupJson(
            @NonNull String storeId,
            @NonNull String actorUserId,
            @NonNull String actorRole) {
        RbacGuard.assertMasterAccess(actorRole, "mengekspor backup lokal");
        UserEntity actor = db.userDao().getById(actorUserId);
        if (actor == null || !actor.isActive || !storeId.equals(actor.storeId)) {
            throw new BackupException("Akun Master aktif tidak ditemukan pada toko ini.");
        }
        RbacGuard.assertMasterAccess(actor.role, "mengekspor backup lokal");
        return exportBackupJson(storeId, actor.role);
    }

    /** Mengekspor 10 tabel operasional toko ke JSON terstruktur dalam 1 snapshot transaksi (khusus Master). */
    @NonNull
    public String exportBackupJson(@NonNull String storeId, @NonNull String actorRole) {
        RbacGuard.assertMasterAccess(actorRole, "mengekspor backup lokal");

        return db.runInTransaction(() -> {
            List<StoreEntity> stores = db.storeDao().getListById(storeId);
            if (stores.isEmpty()) {
                throw new BackupException("Data toko tidak ditemukan untuk di-backup.");
            }

            List<UserEntity> users = db.userDao().getAllForStore(storeId);
            List<ProductEntity> products = db.productDao().getAllProductsForStore(storeId);
            List<String> productIds = new ArrayList<>(products.size());
            for (ProductEntity p : products) productIds.add(p.productId);
            List<ProductUnitEntity> productUnits = ChunkedQuery.fetchInChunks(
                    productIds, db.productDao()::getUnitsForProducts);

            List<TransactionEntity> transactions = db.transactionDao().getAllForStore(storeId);
            List<String> trxIds = new ArrayList<>(transactions.size());
            for (TransactionEntity t : transactions) trxIds.add(t.trxId);
            List<TransactionItemEntity> transactionItems = ChunkedQuery.fetchInChunks(
                    trxIds, db.transactionDao()::getItemsForTransactions);

            List<KasbonRecordEntity> kasbonRecords = db.kasbonDao().getAllForStore(storeId);
            List<KasbonPaymentEntity> kasbonPayments = db.kasbonDao().getAllPaymentsForStore(storeId);
            List<StockPriceLogEntity> stockPriceLogs = db.stockLogDao().getAllForStore(storeId);

            // Saring sync_queue hanya untuk entitas milik toko ini
            Set<String> storeEntityIds = new HashSet<>();
            storeEntityIds.add(storeId);
            for (UserEntity u : users) storeEntityIds.add(u.userId);
            storeEntityIds.addAll(productIds);
            for (ProductUnitEntity u : productUnits) storeEntityIds.add(u.unitId);
            storeEntityIds.addAll(trxIds);
            for (TransactionItemEntity item : transactionItems) storeEntityIds.add(item.itemId);
            for (KasbonRecordEntity k : kasbonRecords) storeEntityIds.add(k.kasbonId);
            for (KasbonPaymentEntity p : kasbonPayments) storeEntityIds.add(p.paymentId);
            for (StockPriceLogEntity l : stockPriceLogs) storeEntityIds.add(l.logId);

            List<SyncQueueEntity> allQueue = db.syncQueueDao().getAllFifo();
            List<SyncQueueEntity> syncQueue = new ArrayList<>();
            for (SyncQueueEntity q : allQueue) {
                if (storeEntityIds.contains(q.entityId)) {
                    syncQueue.add(q);
                }
            }

            JsonObject tables = new JsonObject();
            tables.add("stores", gson.toJsonTree(stores));
            tables.add("users", gson.toJsonTree(users));
            tables.add("products", gson.toJsonTree(products));
            tables.add("product_units", gson.toJsonTree(productUnits));
            tables.add("transactions", gson.toJsonTree(transactions));
            tables.add("transaction_items", gson.toJsonTree(transactionItems));
            tables.add("kasbon_records", gson.toJsonTree(kasbonRecords));
            tables.add("kasbon_payments", gson.toJsonTree(kasbonPayments));
            tables.add("stock_price_logs", gson.toJsonTree(stockPriceLogs));
            tables.add("sync_queue", gson.toJsonTree(syncQueue));

            JsonObject root = new JsonObject();
            root.addProperty("app", PosConstants.APP_NAME);
            root.addProperty("format_version", 1);
            root.addProperty("schema_version", PosDatabase.SCHEMA_VERSION);
            root.addProperty("exported_at", timeProvider.nowUtcIso8601());
            root.addProperty("store_id", storeId);
            root.add("tables", tables);

            return gson.toJson(root);
        });
    }

    /** Memvalidasi struktur JSON, {@code schema_version}, data toko, dan akun Master aktif. */
    @NonNull
    public BackupValidationSummary validateBackupJson(@NonNull String rawJson) {
        JsonObject root = decodeAndValidateRoot(rawJson);
        return buildSummaryFromRoot(root);
    }

    @NonNull
    private BackupValidationSummary buildSummaryFromRoot(@NonNull JsonObject root) {
        int schemaVersion = parseStrictSchemaVersion(root);
        JsonObject tables = root.getAsJsonObject("tables");

        JsonArray storesArr = readArray(tables, "stores");
        JsonArray usersArr = readArray(tables, "users");
        JsonArray productsArr = readArray(tables, "products");
        readArray(tables, "product_units");
        JsonArray trxsArr = readArray(tables, "transactions");
        readArray(tables, "transaction_items");
        JsonArray kasbonsArr = readArray(tables, "kasbon_records");
        readArray(tables, "kasbon_payments");
        readArray(tables, "stock_price_logs");
        readArray(tables, "sync_queue");

        if (storesArr.size() != 1) {
            throw new BackupException(storesArr.size() == 0
                    ? "File backup tidak valid: data toko (stores) kosong."
                    : "File backup tidak valid: hanya mendukung 1 data toko per berkas backup.");
        }
        JsonElement firstStoreElem = storesArr.get(0);
        if (!firstStoreElem.isJsonObject()) {
            throw new BackupException("File backup tidak valid: baris tabel stores rusak.");
        }
        JsonObject primaryStore = firstStoreElem.getAsJsonObject();
        String storeId = readOptionalString(primaryStore, "storeId", "");
        requireNonBlank(storeId, "stores.storeId");
        String storeName = readOptionalString(primaryStore, "storeName", "Toko NATA");
        requireNonBlank(storeName, "stores.storeName");

        boolean hasActiveMasterForStore = false;
        for (JsonElement elem : usersArr) {
            if (!elem.isJsonObject()) {
                throw new BackupException("File backup tidak valid: baris tabel users rusak.");
            }
            JsonObject u = elem.getAsJsonObject();
            String role = readOptionalString(u, "role", "");
            String userStoreId = readOptionalString(u, "storeId", "");
            boolean isActive = readOptionalBoolean(u, "isActive", true);
            if (PosConstants.UserRole.MASTER.equals(role) && isActive && storeId.equals(userStoreId)) {
                hasActiveMasterForStore = true;
                break;
            }
        }
        if (!hasActiveMasterForStore) {
            throw new BackupException("File backup tidak valid: tidak ditemukan akun Master aktif untuk toko tersebut.");
        }

        String exportedAt = readOptionalString(root, "exported_at", "");

        return new BackupValidationSummary(
                storeId,
                storeName,
                schemaVersion,
                exportedAt,
                usersArr.size(),
                productsArr.size(),
                trxsArr.size(),
                kasbonsArr.size());
    }

    /**
     * Mengimpor backup JSON secara ACID setelah verifikasi RBAC Master, {@code schema_version},
     * dan **konfirmasi PIN Master 4 digit** (dengan lockout 5x salah / 30 detik).
     */
    @NonNull
    public BackupRestoreResult restoreBackupJson(
            @NonNull String rawJson,
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String masterPin) {
        RbacGuard.assertMasterAccess(actorRole, "mengimpor backup lokal");
        verifyMasterPin(actorUserId, masterPin);
        return executeValidatedRestore(rawJson, null, false);
    }

    /**
     * Mengimpor backup JSON secara ACID pada perangkat baru/kosong (sebelum setup toko atau pasca reset).
     * Memverifikasi 4-digit {@code backupMasterPin} terhadap akun Master aktif di dalam file backup.
     */
    @NonNull
    public BackupRestoreResult restoreBackupOnFreshDevice(
            @NonNull String rawJson,
            @NonNull String backupMasterPin) {
        if (!AuthRepository.isValidPinFormat(backupMasterPin)) {
            throw new BackupException("PIN Master wajib tepat 4 digit angka.");
        }
        return executeValidatedRestore(rawJson, backupMasterPin, true);
    }

    @NonNull
    private BackupRestoreResult executeValidatedRestore(
            @NonNull String rawJson,
            @Nullable String requiredBackupMasterPin,
            boolean requireEmptyStoreInTx) {
        JsonObject root = decodeAndValidateRoot(rawJson);
        BackupValidationSummary summary = buildSummaryFromRoot(root);
        JsonObject tables = root.getAsJsonObject("tables");

        List<StoreEntity> storeRows;
        List<UserEntity> userRows;
        List<ProductEntity> productRows;
        List<ProductUnitEntity> unitRows;
        List<TransactionEntity> trxRows;
        List<TransactionItemEntity> itemRows;
        List<KasbonRecordEntity> kasbonRows;
        List<KasbonPaymentEntity> paymentRows;
        List<StockPriceLogEntity> logRows;
        List<SyncQueueEntity> queueRows;
        try {
            storeRows = parseList(tables, "stores", new TypeToken<List<StoreEntity>>() {}.getType());
            userRows = parseList(tables, "users", new TypeToken<List<UserEntity>>() {}.getType());
            productRows = parseList(tables, "products", new TypeToken<List<ProductEntity>>() {}.getType());
            unitRows = parseList(tables, "product_units", new TypeToken<List<ProductUnitEntity>>() {}.getType());
            trxRows = parseList(tables, "transactions", new TypeToken<List<TransactionEntity>>() {}.getType());
            itemRows = parseList(tables, "transaction_items", new TypeToken<List<TransactionItemEntity>>() {}.getType());
            kasbonRows = parseList(tables, "kasbon_records", new TypeToken<List<KasbonRecordEntity>>() {}.getType());
            paymentRows = parseList(tables, "kasbon_payments", new TypeToken<List<KasbonPaymentEntity>>() {}.getType());
            logRows = parseList(tables, "stock_price_logs", new TypeToken<List<StockPriceLogEntity>>() {}.getType());
            queueRows = parseList(tables, "sync_queue", new TypeToken<List<SyncQueueEntity>>() {}.getType());
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException | NumberFormatException e) {
            throw new BackupException("File backup tidak valid: tipe kolom tidak sesuai skema (" + e.getMessage() + ").");
        }

        normalizeAndValidateRows(
                storeRows, userRows, productRows, unitRows, trxRows,
                itemRows, kasbonRows, paymentRows, logRows, queueRows);

        StoreEntity targetStore = storeRows.get(0);
        UserEntity restoredMaster = null;
        for (UserEntity u : userRows) {
            if (PosConstants.UserRole.MASTER.equals(u.role)
                    && u.isActive
                    && targetStore.storeId.equals(u.storeId)) {
                if (requiredBackupMasterPin == null
                        || PinHasher.verifyPin(requiredBackupMasterPin, u.pinSalt, u.pinHash)) {
                    restoredMaster = u;
                    break;
                }
            }
        }
        if (restoredMaster == null) {
            if (requiredBackupMasterPin != null) {
                throw new BackupException("Konfirmasi gagal: PIN Master pada file backup tidak cocok.");
            }
            throw new BackupException("Akun Master aktif tidak ditemukan di dalam file backup.");
        }

        try {
            db.runInTransaction(() -> {
                if (requireEmptyStoreInTx && db.storeDao().getPrimaryStore() != null) {
                    throw new BackupException(
                            "Perangkat sudah memiliki data toko aktif. Gunakan restoreBackupJson dengan konfirmasi PIN Master aktif.");
                }
                // Hapus child -> parent + bersihkan pengaturan sensitif toko lama (cegah kebocoran recovery PIN lintas toko)
                db.syncQueueDao().deleteAll();
                db.stockLogDao().deleteAll();
                db.kasbonDao().deleteAllPayments();
                db.kasbonDao().deleteAllRecords();
                db.transactionDao().deleteAllItems();
                db.transactionDao().deleteAllTransactions();
                db.productDao().deleteAllUnits();
                db.productDao().deleteAllProducts();
                db.userDao().deleteAll();
                db.storeDao().deleteAll();
                clearStoreScopedLocalSettings();

                // Insert massal parent -> child (trigger FTS4 otomatis mengindeks ulang products aktif)
                if (!storeRows.isEmpty()) db.storeDao().insertAll(storeRows);
                if (!userRows.isEmpty()) db.userDao().insertAll(userRows);
                if (!productRows.isEmpty()) db.productDao().insertProducts(productRows);
                if (!unitRows.isEmpty()) db.productDao().insertUnits(unitRows);
                if (!trxRows.isEmpty()) db.transactionDao().insertTransactions(trxRows);
                if (!itemRows.isEmpty()) db.transactionDao().insertItems(itemRows);
                if (!kasbonRows.isEmpty()) db.kasbonDao().insertRecords(kasbonRows);
                if (!paymentRows.isEmpty()) db.kasbonDao().insertPayments(paymentRows);
                if (!logRows.isEmpty()) db.stockLogDao().insertAll(logRows);
                if (!queueRows.isEmpty()) db.syncQueueDao().insertAll(queueRows);
            });
        } catch (BackupException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new BackupException("Restore gagal karena integritas data backup tidak valid: " + e.getMessage());
        }

        return new BackupRestoreResult(targetStore, restoredMaster, summary);
    }

    /** Menghapus seluruh data lokal dalam 1 transaksi ACID setelah konfirmasi PIN Master. */
    public void resetLocalStore(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String masterPin) {
        RbacGuard.assertMasterAccess(actorRole, "mereset data toko lokal");
        verifyMasterPin(actorUserId, masterPin);

        db.runInTransaction(() -> {
            db.syncQueueDao().deleteAll();
            db.stockLogDao().deleteAll();
            db.kasbonDao().deleteAllPayments();
            db.kasbonDao().deleteAllRecords();
            db.transactionDao().deleteAllItems();
            db.transactionDao().deleteAllTransactions();
            db.productDao().deleteAllUnits();
            db.productDao().deleteAllProducts();
            db.userDao().deleteAll();
            db.storeDao().deleteAll();
            clearStoreScopedLocalSettings();
        });
    }

    private void clearStoreScopedLocalSettings() {
        db.localSettingDao().deleteByKeys(Arrays.asList(
                PosConstants.LocalSettingKeys.RECOVERY_QUESTION,
                PosConstants.LocalSettingKeys.RECOVERY_ANSWER_HASH,
                PosConstants.LocalSettingKeys.RECOVERY_ANSWER_SALT,
                PosConstants.LocalSettingKeys.RECOVERY_FAILED_ATTEMPTS,
                PosConstants.LocalSettingKeys.RECOVERY_LOCKED_UNTIL,
                PosConstants.LocalSettingKeys.RECEIPT_SHOW_LOGO,
                PosConstants.LocalSettingKeys.LAST_SYNC_AT,
                PosConstants.LocalSettingKeys.APP_LOCK_ENABLED,
                PosConstants.LocalSettingKeys.BIOMETRIC_ENABLED));
    }

    private void verifyMasterPin(@NonNull String actorUserId, @NonNull String masterPin) {
        if (!AuthRepository.isValidPinFormat(masterPin)) {
            throw new BackupException("PIN Master wajib tepat 4 digit angka.");
        }
        UserEntity activeMaster = db.userDao().getById(actorUserId);
        if (activeMaster == null
                || !activeMaster.isActive
                || !PosConstants.UserRole.MASTER.equals(activeMaster.role)) {
            throw new BackupException("Akun Master aktif tidak ditemukan.");
        }
        // Gunakan AuthRepository.verifyPinLogin agar gagal 5x berturut-turut tetap memicu lockout 30 detik
        AuthRepository.PinLoginResult loginResult = authRepository.verifyPinLogin(actorUserId, masterPin);
        if (!loginResult.success) {
            if (loginResult.failureReason == AuthRepository.PinLoginFailureReason.LOCKED_OUT) {
                throw new BackupException("Konfirmasi gagal (PIN Master terkunci): " + loginResult.message);
            }
            throw new BackupException("Konfirmasi gagal: PIN Master yang dimasukkan salah. " + loginResult.message);
        }
    }

    private void normalizeAndValidateRows(
            @NonNull List<StoreEntity> stores,
            @NonNull List<UserEntity> users,
            @NonNull List<ProductEntity> products,
            @NonNull List<ProductUnitEntity> units,
            @NonNull List<TransactionEntity> transactions,
            @NonNull List<TransactionItemEntity> items,
            @NonNull List<KasbonRecordEntity> kasbons,
            @NonNull List<KasbonPaymentEntity> payments,
            @NonNull List<StockPriceLogEntity> logs,
            @NonNull List<SyncQueueEntity> queue) {
        for (StoreEntity s : stores) {
            requireNonBlank(s != null ? s.storeId : null, "stores.storeId");
            requireNonBlank(s.storeName, "stores.storeName");
            if (s.address == null) s.address = "";
            if (s.phone == null) s.phone = "";
            if (s.planType == null || s.planType.isEmpty()) {
                s.planType = PosConstants.PlanType.FREE;
            } else if (!PosConstants.PlanType.FREE.equals(s.planType) && !PosConstants.PlanType.PRO.equals(s.planType)) {
                throw new BackupException("File backup tidak valid: stores.planType tidak dikenali (" + s.planType + ").");
            }
            if (s.receiptHeader == null) s.receiptHeader = "";
            if (s.receiptFooter == null) s.receiptFooter = "Terima kasih telah berbelanja!";
            if (s.paperSize != PosConstants.PAPER_SIZE_58MM && s.paperSize != PosConstants.PAPER_SIZE_80MM) {
                s.paperSize = PosConstants.PAPER_SIZE_58MM;
            }
            if (s.minStockDefault < 0) s.minStockDefault = PosConstants.DEFAULT_MIN_STOCK;
            s.deviceCode = CurrencyFormatter.sanitizeDeviceCode(s.deviceCode);
            if (s.updatedAt == null) s.updatedAt = "";
        }
        for (UserEntity u : users) {
            requireNonBlank(u != null ? u.userId : null, "users.userId");
            requireNonBlank(u.storeId, "users.storeId");
            requireNonBlank(u.fullName, "users.fullName");
            requireNonBlank(u.role, "users.role");
            if (!PosConstants.UserRole.MASTER.equals(u.role) && !PosConstants.UserRole.KASIR.equals(u.role)) {
                throw new BackupException("File backup tidak valid: users.role tidak dikenali (" + u.role + ").");
            }
            requireNonBlank(u.pinHash, "users.pinHash");
            requireNonBlank(u.pinSalt, "users.pinSalt");
            if (u.failedAttempts < 0) u.failedAttempts = 0;
            if (u.updatedAt == null) u.updatedAt = "";
        }
        for (ProductEntity p : products) {
            requireNonBlank(p != null ? p.productId : null, "products.productId");
            requireNonBlank(p.storeId, "products.storeId");
            requireNonBlank(p.name, "products.name");
            if (p.barcode != null && p.barcode.trim().isEmpty()) {
                p.barcode = null;
            }
            if (p.photoPath != null && p.photoPath.trim().isEmpty()) {
                p.photoPath = null;
            }
            if (p.costPrice < 0L || p.sellPrice < 0L || p.stockQty < 0 || p.minStock < 0) {
                throw new BackupException("File backup tidak valid: harga atau stok produk bernilai negatif.");
            }
            if (p.category == null || p.category.trim().isEmpty()) p.category = "Umum";
            if (p.baseUnit == null || p.baseUnit.trim().isEmpty()) p.baseUnit = "Pcs";
            if (p.syncStatus == null || p.syncStatus.isEmpty()) p.syncStatus = PosConstants.SyncStatus.SYNCED;
            if (p.updatedAt == null) p.updatedAt = "";
        }
        for (ProductUnitEntity u : units) {
            requireNonBlank(u != null ? u.unitId : null, "product_units.unitId");
            requireNonBlank(u.productId, "product_units.productId");
            requireNonBlank(u.unitName, "product_units.unitName");
            if (u.conversionQty < 1 || u.unitPrice < 0L) {
                throw new BackupException("File backup tidak valid: product_units konversi/harga tidak valid.");
            }
            if (u.updatedAt == null) u.updatedAt = "";
        }
        for (TransactionEntity t : transactions) {
            requireNonBlank(t != null ? t.trxId : null, "transactions.trxId");
            requireNonBlank(t.storeId, "transactions.storeId");
            requireNonBlank(t.invoiceNo, "transactions.invoiceNo");
            requireNonBlank(t.cashierId, "transactions.cashierId");
            requireNonBlank(t.trxDate, "transactions.trxDate");
            requireNonBlank(t.paymentMethod, "transactions.paymentMethod");
            if (t.voidByUserId != null && t.voidByUserId.trim().isEmpty()) {
                t.voidByUserId = null;
            }
            if (t.subtotal < 0L || t.discountAmount < 0L || t.totalAmount < 0L || t.paidAmount < 0L || t.changeAmount < 0L) {
                throw new BackupException("File backup tidak valid: nominal transaksi bernilai negatif.");
            }
            if (t.status == null || t.status.isEmpty()) t.status = PosConstants.TransactionStatus.COMPLETED;
            if (!PosConstants.TransactionStatus.COMPLETED.equals(t.status) && !PosConstants.TransactionStatus.VOID.equals(t.status)) {
                throw new BackupException("File backup tidak valid: transactions.status tidak dikenali (" + t.status + ").");
            }
            if (t.syncStatus == null || t.syncStatus.isEmpty()) t.syncStatus = PosConstants.SyncStatus.SYNCED;
            if (t.updatedAt == null) t.updatedAt = "";
        }
        for (TransactionItemEntity i : items) {
            requireNonBlank(i != null ? i.itemId : null, "transaction_items.itemId");
            requireNonBlank(i.trxId, "transaction_items.trxId");
            requireNonBlank(i.productId, "transaction_items.productId");
            requireNonBlank(i.productNameSnapshot, "transaction_items.productNameSnapshot");
            requireNonBlank(i.unitNameSnapshot, "transaction_items.unitNameSnapshot");
            if (i.qty < 1 || i.conversionQtySnapshot < 1
                    || i.sellPriceSnapshot < 0L || i.costPriceSnapshot < 0L
                    || i.itemDiscount < 0L || i.lineSubtotal < 0L) {
                throw new BackupException("File backup tidak valid: transaction_items qty/konversi/nominal tidak valid.");
            }
        }
        for (KasbonRecordEntity k : kasbons) {
            requireNonBlank(k != null ? k.kasbonId : null, "kasbon_records.kasbonId");
            requireNonBlank(k.storeId, "kasbon_records.storeId");
            requireNonBlank(k.trxId, "kasbon_records.trxId");
            requireNonBlank(k.customerName, "kasbon_records.customerName");
            if (k.totalDebt < 0L || k.paidDebt < 0L) {
                throw new BackupException("File backup tidak valid: nominal kasbon bernilai negatif.");
            }
            if (k.status == null || k.status.isEmpty()) k.status = PosConstants.KasbonStatus.BELUM_LUNAS;
            if (!PosConstants.KasbonStatus.BELUM_LUNAS.equals(k.status)
                    && !PosConstants.KasbonStatus.LUNAS.equals(k.status)
                    && !PosConstants.KasbonStatus.VOID.equals(k.status)) {
                throw new BackupException("File backup tidak valid: kasbon_records.status tidak dikenali.");
            }
            if (k.syncStatus == null || k.syncStatus.isEmpty()) k.syncStatus = PosConstants.SyncStatus.SYNCED;
            if (k.updatedAt == null) k.updatedAt = "";
        }
        for (KasbonPaymentEntity p : payments) {
            requireNonBlank(p != null ? p.paymentId : null, "kasbon_payments.paymentId");
            requireNonBlank(p.kasbonId, "kasbon_payments.kasbonId");
            requireNonBlank(p.storeId, "kasbon_payments.storeId");
            requireNonBlank(p.paymentMethod, "kasbon_payments.paymentMethod");
            requireNonBlank(p.receivedByUserId, "kasbon_payments.receivedByUserId");
            if (p.amount <= 0L) {
                throw new BackupException("File backup tidak valid: nominal pembayaran kasbon harus > 0.");
            }
            if (p.paidAt == null) p.paidAt = "";
            if (p.syncStatus == null || p.syncStatus.isEmpty()) p.syncStatus = PosConstants.SyncStatus.SYNCED;
        }
        for (StockPriceLogEntity l : logs) {
            requireNonBlank(l != null ? l.logId : null, "stock_price_logs.logId");
            requireNonBlank(l.storeId, "stock_price_logs.storeId");
            requireNonBlank(l.productId, "stock_price_logs.productId");
            requireNonBlank(l.actorUserId, "stock_price_logs.actorUserId");
            requireNonBlank(l.actorRole, "stock_price_logs.actorRole");
            requireNonBlank(l.actionType, "stock_price_logs.actionType");
            if (l.note == null) l.note = "";
            if (l.createdAt == null) l.createdAt = "";
            if (l.syncStatus == null || l.syncStatus.isEmpty()) l.syncStatus = PosConstants.SyncStatus.SYNCED;
        }
        for (SyncQueueEntity q : queue) {
            requireNonBlank(q != null ? q.queueId : null, "sync_queue.queueId");
            requireNonBlank(q.entityType, "sync_queue.entityType");
            requireNonBlank(q.entityId, "sync_queue.entityId");
            requireNonBlank(q.operation, "sync_queue.operation");
            if (q.payloadJson == null) q.payloadJson = "{}";
            if (q.status == null || q.status.isEmpty()) q.status = PosConstants.SyncQueueStatus.PENDING;
            if (q.createdAt == null) q.createdAt = "";
        }
    }

    private static void requireNonBlank(@Nullable String value, @NonNull String fieldName) {
        if (value == null || value.trim().isEmpty()) {
            throw new BackupException("File backup tidak valid: kolom wajib \"" + fieldName + "\" kosong.");
        }
    }

    @NonNull
    private JsonObject decodeAndValidateRoot(@NonNull String rawJson) {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(rawJson);
        } catch (JsonParseException e) {
            throw new BackupException("File backup tidak valid: format JSON rusak atau tidak dapat dibaca.");
        }
        if (!parsed.isJsonObject()) {
            throw new BackupException("File backup tidak valid: struktur akar JSON harus berupa objek.");
        }
        JsonObject root = parsed.getAsJsonObject();
        parseStrictSchemaVersion(root);
        if (!root.has("tables") || !root.get("tables").isJsonObject()) {
            throw new BackupException("File backup tidak valid: objek tables tidak ditemukan.");
        }
        return root;
    }

    private static int parseStrictSchemaVersion(@NonNull JsonObject root) {
        if (!root.has("schema_version") || !root.get("schema_version").isJsonPrimitive()
                || !root.get("schema_version").getAsJsonPrimitive().isNumber()) {
            throw new BackupException("File backup tidak valid: field schema_version tidak ditemukan.");
        }
        int schemaVersion;
        try {
            BigDecimal bd = new BigDecimal(root.get("schema_version").getAsString());
            schemaVersion = bd.intValueExact();
        } catch (ArithmeticException | NumberFormatException | IllegalStateException e) {
            throw new BackupException("File backup tidak valid: schema_version harus bilangan bulat yang valid.");
        }
        if (schemaVersion < MIN_SUPPORTED_SCHEMA_VERSION || schemaVersion > PosDatabase.SCHEMA_VERSION) {
            throw new BackupException(
                    "Versi skema backup (v" + schemaVersion + ") tidak kompatibel dengan versi aplikasi saat ini (v"
                            + PosDatabase.SCHEMA_VERSION + ").");
        }
        return schemaVersion;
    }

    @NonNull
    private static String readOptionalString(@NonNull JsonObject obj, @NonNull String key, @NonNull String fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        JsonElement el = obj.get(key);
        if (!el.isJsonPrimitive()) {
            throw new BackupException("File backup tidak valid: field \"" + key + "\" harus berupa teks.");
        }
        return el.getAsString();
    }

    private static boolean readOptionalBoolean(@NonNull JsonObject obj, @NonNull String key, boolean fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        JsonElement el = obj.get(key);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
            throw new BackupException("File backup tidak valid: field \"" + key + "\" harus berupa boolean.");
        }
        return el.getAsBoolean();
    }

    @NonNull
    private JsonArray readArray(@NonNull JsonObject tables, @NonNull String key) {
        if (!tables.has(key) || tables.get(key).isJsonNull()) {
            return new JsonArray();
        }
        JsonElement elem = tables.get(key);
        if (!elem.isJsonArray()) {
            throw new BackupException("File backup tidak valid: tabel \"" + key + "\" harus berupa array.");
        }
        return elem.getAsJsonArray();
    }

    @NonNull
    private <T> List<T> parseList(@NonNull JsonObject tables, @NonNull String key, @NonNull Type listType) {
        JsonArray arr = readArray(tables, key);
        if (arr.size() == 0) {
            return Collections.emptyList();
        }
        List<T> parsed = gson.fromJson(arr, listType);
        return parsed == null ? Collections.emptyList() : parsed;
    }
}
