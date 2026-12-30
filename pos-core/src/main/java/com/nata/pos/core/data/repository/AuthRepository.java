package com.nata.pos.core.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.LocalSettingEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.SyncQueueEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.PinHasher;
import com.nata.pos.core.util.TimeProvider;
import com.nata.pos.core.util.UuidGenerator;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Repository Autentikasi, First-Time Setup, Verifikasi PIN 4 digit Salted SHA-256,
 * Lockout 30 detik setelah 5x salah, Pemulihan PIN Lokal, & Manajemen Kasir (RBAC Master).
 */
public class AuthRepository {
    private static final Pattern PIN_PATTERN = Pattern.compile("^\\d{4}$");

    private final PosDatabase db;
    private final TimeProvider timeProvider;
    private final Gson gson = new Gson();

    public AuthRepository(@NonNull PosDatabase db) {
        this(db, TimeProvider.system());
    }

    public AuthRepository(@NonNull PosDatabase db, @NonNull TimeProvider timeProvider) {
        this.db = db;
        this.timeProvider = timeProvider;
    }

    public enum PinLoginFailureReason {
        USER_NOT_FOUND,
        USER_INACTIVE,
        INVALID_PIN_FORMAT,
        WRONG_PIN,
        LOCKED_OUT
    }

    public static final class PinLoginResult {
        public final boolean success;
        @Nullable public final UserEntity user;
        @Nullable public final StoreEntity store;
        @Nullable public final PinLoginFailureReason failureReason;
        public final int remainingAttempts;
        public final int remainingLockoutSeconds;
        @Nullable public final Instant lockedUntil;
        @NonNull public final String message;

        private PinLoginResult(
                boolean success,
                @Nullable UserEntity user,
                @Nullable StoreEntity store,
                @Nullable PinLoginFailureReason failureReason,
                int remainingAttempts,
                int remainingLockoutSeconds,
                @Nullable Instant lockedUntil,
                @NonNull String message) {
            this.success = success;
            this.user = user;
            this.store = store;
            this.failureReason = failureReason;
            this.remainingAttempts = remainingAttempts;
            this.remainingLockoutSeconds = remainingLockoutSeconds;
            this.lockedUntil = lockedUntil;
            this.message = message;
        }

        public static PinLoginResult ok(@NonNull UserEntity user, @NonNull StoreEntity store) {
            return new PinLoginResult(
                    true, user, store, null, PosConstants.MAX_FAILED_PIN_ATTEMPTS, 0, null, "");
        }

        public static PinLoginResult fail(
                @NonNull PinLoginFailureReason reason,
                @NonNull String message,
                int remainingAttempts,
                int remainingLockoutSeconds,
                @Nullable Instant lockedUntil) {
            return new PinLoginResult(
                    false, null, null, reason, remainingAttempts, remainingLockoutSeconds, lockedUntil, message);
        }
    }

    public static final class CashierHistorySummary {
        public final int transactionCount;
        public final int kasbonPaymentCount;
        public final int auditLogCount;

        public CashierHistorySummary(int transactionCount, int kasbonPaymentCount, int auditLogCount) {
            this.transactionCount = transactionCount;
            this.kasbonPaymentCount = kasbonPaymentCount;
            this.auditLogCount = auditLogCount;
        }

        public boolean hasHistory() {
            return (transactionCount + kasbonPaymentCount + auditLogCount) > 0;
        }
    }

    public static boolean isValidPinFormat(@Nullable String pin) {
        return pin != null && PIN_PATTERN.matcher(pin).matches();
    }

    @NonNull
    public String getOrCreateDeviceId() {
        return db.runInTransaction(() -> {
            String existing = db.localSettingDao().getValue(PosConstants.LocalSettingKeys.DEVICE_ID);
            if (existing != null && !existing.trim().isEmpty()) {
                return existing;
            }
            String created = UuidGenerator.nextUuidV4();
            db.localSettingDao().upsert(
                    new LocalSettingEntity(
                            PosConstants.LocalSettingKeys.DEVICE_ID,
                            created,
                            timeProvider.nowUtcIso8601()));
            return created;
        });
    }

    /** First-Time Setup Toko Lokal (Plan Free / Pro) dalam 1 transaksi ACID. */
    @NonNull
    public StoreEntity completeFirstTimeSetup(
            @NonNull String storeName,
            @NonNull String ownerName,
            @NonNull String masterPin,
            @NonNull String recoveryQuestion,
            @NonNull String recoveryAnswer,
            @NonNull String planType,
            @Nullable String initialCashierName,
            @Nullable String initialCashierPin) {
        String cleanStore = storeName.trim();
        String cleanOwner = ownerName.trim();
        String cleanQuestion = recoveryQuestion.trim();
        String cleanAnswer = recoveryAnswer.trim().toLowerCase(Locale.ROOT);

        if (cleanStore.length() < 2) {
            throw new PosValidationException("Nama toko minimal 2 karakter.");
        }
        if (cleanOwner.length() < 2) {
            throw new PosValidationException("Nama pemilik minimal 2 karakter.");
        }
        if (!isValidPinFormat(masterPin)) {
            throw new PosValidationException("PIN Master wajib tepat 4 digit angka.");
        }
        if (cleanQuestion.isEmpty() || cleanAnswer.length() < 2) {
            throw new PosValidationException("Pertanyaan dan jawaban pemulihan wajib diisi (min. 2 karakter).");
        }
        if (!PosConstants.PlanType.VALUES.contains(planType)) {
            throw new PosValidationException("Tipe paket tidak valid: " + planType);
        }

        boolean hasCashierName = initialCashierName != null && !initialCashierName.trim().isEmpty();
        boolean hasCashierPin = initialCashierPin != null && !initialCashierPin.trim().isEmpty();
        if (hasCashierName || hasCashierPin) {
            if (!hasCashierName || initialCashierName.trim().length() < 2) {
                throw new PosValidationException("Nama kasir awal minimal 2 karakter.");
            }
            if (!isValidPinFormat(initialCashierPin)) {
                throw new PosValidationException("PIN kasir awal wajib tepat 4 digit angka.");
            }
        }

        String deviceId = getOrCreateDeviceId();
        String nowIso = timeProvider.nowUtcIso8601();

        return db.runInTransaction(() -> {
            if (db.storeDao().getPrimaryStore() != null) {
                throw new PosValidationException(
                        "Toko lokal sudah terdaftar. Gunakan reset data terlebih dahulu untuk setup ulang.");
            }

            String storeId = UuidGenerator.nextUuidV4();
            StoreEntity store = new StoreEntity(storeId, cleanStore);
            store.planType = planType;
            store.receiptHeader = cleanStore.toUpperCase(Locale.ROOT);
            store.receiptFooter = "Terima kasih telah berbelanja di " + cleanStore + "!";
            store.paperSize = PosConstants.PAPER_SIZE_58MM;
            store.minStockDefault = PosConstants.DEFAULT_MIN_STOCK;
            store.deviceCode = "D1";
            store.updatedAt = nowIso;
            db.storeDao().insert(store);

            String masterSalt = PinHasher.generateSalt();
            UserEntity master = new UserEntity(
                    UuidGenerator.nextUuidV4(),
                    storeId,
                    cleanOwner,
                    PosConstants.UserRole.MASTER,
                    PinHasher.hashPin(masterPin, masterSalt),
                    masterSalt);
            master.deviceId = deviceId;
            master.updatedAt = nowIso;
            db.userDao().insert(master);

            if (hasCashierName && hasCashierPin) {
                String cashierSalt = PinHasher.generateSalt();
                UserEntity kasir = new UserEntity(
                        UuidGenerator.nextUuidV4(),
                        storeId,
                        initialCashierName.trim(),
                        PosConstants.UserRole.KASIR,
                        PinHasher.hashPin(initialCashierPin, cashierSalt),
                        cashierSalt);
                kasir.deviceId = deviceId;
                kasir.updatedAt = nowIso;
                db.userDao().insert(kasir);
            }

            String answerSalt = PinHasher.generateSalt();
            db.localSettingDao().upsert(new LocalSettingEntity(
                    PosConstants.LocalSettingKeys.RECOVERY_QUESTION, cleanQuestion, nowIso));
            db.localSettingDao().upsert(new LocalSettingEntity(
                    PosConstants.LocalSettingKeys.RECOVERY_ANSWER_SALT, answerSalt, nowIso));
            db.localSettingDao().upsert(new LocalSettingEntity(
                    PosConstants.LocalSettingKeys.RECOVERY_ANSWER_HASH,
                    PinHasher.hashPin(cleanAnswer, answerSalt),
                    nowIso));
            db.localSettingDao().deleteByKeys(Arrays.asList(
                    PosConstants.LocalSettingKeys.RECOVERY_FAILED_ATTEMPTS,
                    PosConstants.LocalSettingKeys.RECOVERY_LOCKED_UNTIL));

            return store;
        });
    }

    /** Setup awal mode 1 user (pemilik tunggal) beserta preferensi kunci layar & sidik jari. */
    @NonNull
    public StoreEntity completeSingleUserSetup(
            @NonNull String storeName,
            @NonNull String ownerName,
            @NonNull String securityPin,
            @NonNull String recoveryQuestion,
            @NonNull String recoveryAnswer,
            @NonNull String planType,
            boolean appLockEnabled,
            boolean biometricEnabled) {
        return db.runInTransaction(() -> {
            StoreEntity store = completeFirstTimeSetup(
                    storeName,
                    ownerName,
                    securityPin,
                    recoveryQuestion,
                    recoveryAnswer,
                    planType,
                    null,
                    null);
            String nowIso = timeProvider.nowUtcIso8601();
            db.localSettingDao().upsert(new LocalSettingEntity(
                    PosConstants.LocalSettingKeys.APP_LOCK_ENABLED,
                    String.valueOf(appLockEnabled),
                    nowIso));
            db.localSettingDao().upsert(new LocalSettingEntity(
                    PosConstants.LocalSettingKeys.BIOMETRIC_ENABLED,
                    String.valueOf(appLockEnabled && biometricEnabled),
                    nowIso));
            return store;
        });
    }

    /** Kunci layar aktif secara default agar toko tetap aman kecuali dimatikan pemilik di Profil. */
    public boolean isAppLockEnabled() {
        String raw = db.localSettingDao().getValue(PosConstants.LocalSettingKeys.APP_LOCK_ENABLED);
        return raw == null || !"false".equalsIgnoreCase(raw.trim());
    }

    public void setAppLockEnabled(boolean enabled) {
        String nowIso = timeProvider.nowUtcIso8601();
        db.runInTransaction(() -> {
            db.localSettingDao().upsert(new LocalSettingEntity(
                    PosConstants.LocalSettingKeys.APP_LOCK_ENABLED,
                    String.valueOf(enabled),
                    nowIso));
            if (!enabled) {
                db.localSettingDao().upsert(new LocalSettingEntity(
                        PosConstants.LocalSettingKeys.BIOMETRIC_ENABLED,
                        "false",
                        nowIso));
            }
        });
    }

    public boolean isBiometricEnabled() {
        if (!isAppLockEnabled()) return false;
        String raw = db.localSettingDao().getValue(PosConstants.LocalSettingKeys.BIOMETRIC_ENABLED);
        return "true".equalsIgnoreCase(raw != null ? raw.trim() : "");
    }

    public void setBiometricEnabled(boolean enabled) {
        String nowIso = timeProvider.nowUtcIso8601();
        db.runInTransaction(() -> {
            if (enabled) {
                db.localSettingDao().upsert(new LocalSettingEntity(
                        PosConstants.LocalSettingKeys.APP_LOCK_ENABLED,
                        "true",
                        nowIso));
            }
            db.localSettingDao().upsert(new LocalSettingEntity(
                    PosConstants.LocalSettingKeys.BIOMETRIC_ENABLED,
                    String.valueOf(enabled),
                    nowIso));
        });
    }

    /** Mengambil akun pemilik tunggal yang aktif pada toko lokal. */
    @Nullable
    public UserEntity getSingleOwnerAccount(@NonNull String storeId) {
        List<UserEntity> masters = db.userDao().getActiveForStoreByRole(storeId, PosConstants.UserRole.MASTER);
        if (!masters.isEmpty()) {
            return masters.get(0);
        }
        List<UserEntity> active = db.userDao().getActiveForStore(storeId);
        return active.isEmpty() ? null : active.get(0);
    }

    /** Membuka sesi pemilik tunggal setelah verifikasi sidik jari perangkat dinyatakan valid. */
    @NonNull
    public PinLoginResult unlockWithBiometric(@NonNull String storeId) {
        return db.runInTransaction(() -> {
            UserEntity owner = getSingleOwnerAccount(storeId);
            if (owner == null) {
                return PinLoginResult.fail(
                        PinLoginFailureReason.USER_NOT_FOUND,
                        "Akun pengguna tidak ditemukan.", 0, 0, null);
            }
            if (!owner.isActive) {
                return PinLoginResult.fail(
                        PinLoginFailureReason.USER_INACTIVE,
                        "Akun pengguna tidak aktif.", 0, 0, null);
            }
            String nowIso = timeProvider.nowUtcIso8601();
            String deviceId = getOrCreateDeviceId();
            db.userDao().recordSuccessfulLogin(owner.userId, deviceId, nowIso);
            UserEntity updated = db.userDao().getById(owner.userId);
            StoreEntity store = db.storeDao().getById(owner.storeId);
            if (updated == null || store == null) {
                return PinLoginResult.fail(
                        PinLoginFailureReason.USER_NOT_FOUND,
                        "Data toko tidak ditemukan.", 0, 0, null);
            }
            return PinLoginResult.ok(updated, store);
        });
    }

    public int getRemainingLockoutSeconds(@NonNull UserEntity user) {
        Instant lockedUntil = TimeProvider.tryParseIso(user.lockedUntil);
        if (lockedUntil == null) return 0;
        long diffMs = Duration.between(timeProvider.nowUtc(), lockedUntil).toMillis();
        if (diffMs <= 0) return 0;
        return (int) Math.ceil(diffMs / 1000.0);
    }

    /** Verifikasi PIN 4 digit salted SHA-256 + lockout 30 detik setelah 5x salah. */
    @NonNull
    public PinLoginResult verifyPinLogin(@NonNull String userId, @NonNull String pin) {
        return db.runInTransaction(() -> {
            UserEntity user = db.userDao().getById(userId);
            if (user == null) {
                return PinLoginResult.fail(
                        PinLoginFailureReason.USER_NOT_FOUND,
                        "Akun pengguna tidak ditemukan.", 0, 0, null);
            }
            if (!user.isActive) {
                return PinLoginResult.fail(
                        PinLoginFailureReason.USER_INACTIVE,
                        "Akun ini telah dinonaktifkan oleh Master.", 0, 0, null);
            }

            Instant now = timeProvider.nowUtc();
            Instant lockedUntil = TimeProvider.tryParseIso(user.lockedUntil);
            if (lockedUntil != null && now.isBefore(lockedUntil)) {
                int remainingSec = (int) Math.ceil(Duration.between(now, lockedUntil).toMillis() / 1000.0);
                return PinLoginResult.fail(
                        PinLoginFailureReason.LOCKED_OUT,
                        "Terlalu banyak percobaan salah. Coba lagi dalam " + remainingSec + " detik.",
                        0, remainingSec, lockedUntil);
            }

            if (!isValidPinFormat(pin)) {
                int remaining = PosConstants.MAX_FAILED_PIN_ATTEMPTS
                        - (user.failedAttempts % PosConstants.MAX_FAILED_PIN_ATTEMPTS);
                return PinLoginResult.fail(
                        PinLoginFailureReason.INVALID_PIN_FORMAT,
                        "PIN harus terdiri dari 4 digit angka.", remaining, 0, null);
            }

            String nowIso = TimeProvider.formatUtcIso8601(now);
            if (PinHasher.verifyPin(pin, user.pinSalt, user.pinHash)) {
                String deviceId = getOrCreateDeviceId();
                db.userDao().recordSuccessfulLogin(user.userId, deviceId, nowIso);
                UserEntity updated = db.userDao().getById(user.userId);
                StoreEntity store = db.storeDao().getById(user.storeId);
                if (updated == null || store == null) {
                    return PinLoginResult.fail(
                            PinLoginFailureReason.USER_NOT_FOUND,
                            "Data toko tidak ditemukan.", 0, 0, null);
                }
                return PinLoginResult.ok(updated, store);
            }

            boolean lockoutExpired = lockedUntil != null && !now.isBefore(lockedUntil);
            int previousAttempts = lockoutExpired ? 0 : user.failedAttempts;
            int nextAttempts = previousAttempts + 1;

            if (nextAttempts >= PosConstants.MAX_FAILED_PIN_ATTEMPTS) {
                Instant nextLockUntil = now.plusMillis(PosConstants.PIN_LOCKOUT_DURATION_MS);
                db.userDao().recordFailedPinAttempt(
                        user.userId, nextAttempts, TimeProvider.formatUtcIso8601(nextLockUntil), nowIso);
                return PinLoginResult.fail(
                        PinLoginFailureReason.LOCKED_OUT,
                        "PIN salah " + PosConstants.MAX_FAILED_PIN_ATTEMPTS
                                + "x berturut-turut. Input dikunci "
                                + PosConstants.PIN_LOCKOUT_DURATION_SECONDS + " detik.",
                        0, PosConstants.PIN_LOCKOUT_DURATION_SECONDS, nextLockUntil);
            }

            db.userDao().recordFailedPinAttempt(user.userId, nextAttempts, null, nowIso);
            int remaining = PosConstants.MAX_FAILED_PIN_ATTEMPTS - nextAttempts;
            return PinLoginResult.fail(
                    PinLoginFailureReason.WRONG_PIN,
                    "PIN salah. Sisa percobaan: " + remaining + " dari " + PosConstants.MAX_FAILED_PIN_ATTEMPTS + ".",
                    remaining, 0, null);
        });
    }

    /** Reset PIN Master offline menggunakan jawaban pertanyaan pemulihan lokal (dengan lockout 5x / 30 detik). */
    public boolean resetMasterPinWithRecovery(
            @NonNull String storeId,
            @NonNull String recoveryAnswer,
            @NonNull String newPin) {
        if (!isValidPinFormat(newPin)) {
            throw new PosValidationException("PIN baru wajib tepat 4 digit angka.");
        }
        return db.runInTransaction(() -> {
            Instant now = timeProvider.nowUtc();
            String nowIso = TimeProvider.formatUtcIso8601(now);

            String lockedUntilStr = db.localSettingDao().getValue(PosConstants.LocalSettingKeys.RECOVERY_LOCKED_UNTIL);
            Instant lockedUntil = TimeProvider.tryParseIso(lockedUntilStr);
            if (lockedUntil != null && now.isBefore(lockedUntil)) {
                int remainingSec = (int) Math.ceil(Duration.between(now, lockedUntil).toMillis() / 1000.0);
                throw new PosValidationException(
                        "Terlalu banyak percobaan jawaban pemulihan salah. Coba lagi dalam " + remainingSec + " detik.");
            }

            String expectedHash = db.localSettingDao().getValue(PosConstants.LocalSettingKeys.RECOVERY_ANSWER_HASH);
            String salt = db.localSettingDao().getValue(PosConstants.LocalSettingKeys.RECOVERY_ANSWER_SALT);
            if (expectedHash == null || salt == null) return false;

            String normalized = recoveryAnswer.trim().toLowerCase(Locale.ROOT);
            if (!PinHasher.verifyPin(normalized, salt, expectedHash)) {
                boolean lockoutExpired = lockedUntil != null && !now.isBefore(lockedUntil);
                int prevAttempts = 0;
                if (lockoutExpired) {
                    db.localSettingDao().deleteByKeys(
                            Collections.singletonList(PosConstants.LocalSettingKeys.RECOVERY_LOCKED_UNTIL));
                } else {
                    String prevStr = db.localSettingDao().getValue(PosConstants.LocalSettingKeys.RECOVERY_FAILED_ATTEMPTS);
                    if (prevStr != null) {
                        try {
                            prevAttempts = Integer.parseInt(prevStr);
                        } catch (NumberFormatException ignored) {
                            prevAttempts = 0;
                        }
                    }
                }
                int nextAttempts = prevAttempts + 1;
                db.localSettingDao().upsert(new LocalSettingEntity(
                        PosConstants.LocalSettingKeys.RECOVERY_FAILED_ATTEMPTS,
                        String.valueOf(nextAttempts),
                        nowIso));
                if (nextAttempts >= PosConstants.MAX_FAILED_PIN_ATTEMPTS) {
                    Instant nextLock = now.plusMillis(PosConstants.PIN_LOCKOUT_DURATION_MS);
                    db.localSettingDao().upsert(new LocalSettingEntity(
                            PosConstants.LocalSettingKeys.RECOVERY_LOCKED_UNTIL,
                            TimeProvider.formatUtcIso8601(nextLock),
                            nowIso));
                }
                return false;
            }

            List<UserEntity> masters = db.userDao().getActiveForStoreByRole(storeId, PosConstants.UserRole.MASTER);
            if (masters.isEmpty()) return false;

            String newSalt = PinHasher.generateSalt();
            String masterId = masters.get(0).userId;
            db.userDao().updateUserPin(
                    masterId,
                    PinHasher.hashPin(newPin, newSalt),
                    newSalt,
                    nowIso);
            db.localSettingDao().deleteByKeys(Arrays.asList(
                    PosConstants.LocalSettingKeys.RECOVERY_FAILED_ATTEMPTS,
                    PosConstants.LocalSettingKeys.RECOVERY_LOCKED_UNTIL));
            UserEntity updatedMaster = db.userDao().getById(masterId);
            if (updatedMaster != null) {
                enqueueSyncIfPro(storeId, "users", updatedMaster.userId, PosConstants.SyncOperation.UPSERT, updatedMaster, nowIso);
            }
            return true;
        });
    }

    /** Menambah akun Kasir dengan verifikasi akun Master aktif di DB. */
    @NonNull
    public UserEntity createCashierAccount(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String storeId,
            @NonNull String fullName,
            @NonNull String pin) {
        assertActiveMasterInDb(actorUserId, actorRole, storeId, "menambah akun Kasir");
        return createCashierAccount(PosConstants.UserRole.MASTER, storeId, fullName, pin);
    }

    @NonNull
    public UserEntity createCashierAccount(
            @NonNull String actorRole,
            @NonNull String storeId,
            @NonNull String fullName,
            @NonNull String pin) {
        RbacGuard.assertMasterAccess(actorRole, "menambah akun Kasir");
        String cleanName = fullName.trim();
        if (cleanName.length() < 2) {
            throw new PosValidationException("Nama kasir minimal 2 karakter.");
        }
        if (!isValidPinFormat(pin)) {
            throw new PosValidationException("PIN Kasir wajib tepat 4 digit angka.");
        }

        String salt = PinHasher.generateSalt();
        String nowIso = timeProvider.nowUtcIso8601();
        return db.runInTransaction(() -> {
            UserEntity cashier = new UserEntity(
                    UuidGenerator.nextUuidV4(),
                    storeId,
                    cleanName,
                    PosConstants.UserRole.KASIR,
                    PinHasher.hashPin(pin, salt),
                    salt);
            cashier.deviceId = getOrCreateDeviceId();
            cashier.updatedAt = nowIso;
            db.userDao().insert(cashier);
            enqueueSyncIfPro(storeId, "users", cashier.userId, PosConstants.SyncOperation.UPSERT, cashier, nowIso);
            return cashier;
        });
    }

    /**
     * Memperbarui nama, status aktif, dan (opsional) PIN akun Kasir secara atomik (1 transaksi ACID)
     * dengan validasi format PIN & RBAC Master di DB sebelum menulis apa pun, serta antrekan sync PRO.
     */
    @NonNull
    public UserEntity updateCashierAccount(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String storeId,
            @NonNull String cashierUserId,
            @NonNull String newFullName,
            boolean isActive,
            @Nullable String newPin) {
        String cleanName = newFullName.trim();
        if (cleanName.length() < 2) {
            throw new PosValidationException("Nama kasir minimal 2 karakter.");
        }
        String cleanPin = newPin == null ? "" : newPin.trim();
        if (!cleanPin.isEmpty() && !isValidPinFormat(cleanPin)) {
            throw new PosValidationException("PIN Kasir wajib tepat 4 digit angka.");
        }

        return db.runInTransaction(() -> {
            assertActiveMasterInDb(actorUserId, actorRole, storeId, "mengubah akun Kasir");
            UserEntity fresh = db.userDao().getById(cashierUserId);
            if (fresh == null
                    || !storeId.equals(fresh.storeId)
                    || !PosConstants.UserRole.KASIR.equals(fresh.role)) {
                throw new PosValidationException("Akun Kasir tidak ditemukan pada toko ini.");
            }
            String nowIso = timeProvider.nowUtcIso8601();
            fresh.fullName = cleanName;
            fresh.isActive = isActive;
            fresh.updatedAt = nowIso;
            if (!cleanPin.isEmpty()) {
                String salt = PinHasher.generateSalt();
                fresh.pinSalt = salt;
                fresh.pinHash = PinHasher.hashPin(cleanPin, salt);
                fresh.failedAttempts = 0;
                fresh.lockedUntil = null;
            }
            db.userDao().update(fresh);
            enqueueSyncIfPro(storeId, "users", fresh.userId, PosConstants.SyncOperation.UPSERT, fresh, nowIso);
            return fresh;
        });
    }

    /**
     * Mengubah PIN Master secara atomik setelah memverifikasi PIN saat ini (termasuk lockout 5x / 30 detik),
     * mengantrekan sync PRO, dan mengembalikan {@link UserEntity} terbaru agar state memori sinkron.
     */
    @NonNull
    public UserEntity changeMasterPin(
            @NonNull String masterUserId,
            @NonNull String currentPin,
            @NonNull String newPin) {
        if (!isValidPinFormat(currentPin) || !isValidPinFormat(newPin)) {
            throw new PosValidationException("PIN lama dan PIN baru wajib tepat 4 digit angka.");
        }
        UserEntity preCheck = db.userDao().getById(masterUserId);
        if (preCheck == null || !preCheck.isActive) {
            throw new PosValidationException("Akun Master aktif tidak ditemukan.");
        }
        RbacGuard.assertMasterAccess(preCheck.role, "mengubah PIN Master");

        PinLoginResult check = verifyPinLogin(masterUserId, currentPin);
        if (!check.success || check.user == null) {
            throw new PosValidationException("PIN lama salah: " + check.message);
        }
        RbacGuard.assertMasterAccess(check.user.role, "mengubah PIN Master");

        return db.runInTransaction(() -> {
            UserEntity fresh = db.userDao().getById(masterUserId);
            if (fresh == null || !fresh.isActive || !PosConstants.UserRole.MASTER.equals(fresh.role)) {
                throw new PosValidationException("Akun Master aktif tidak ditemukan.");
            }
            String nowIso = timeProvider.nowUtcIso8601();
            String newSalt = PinHasher.generateSalt();
            String newHash = PinHasher.hashPin(newPin, newSalt);
            db.userDao().updateUserPin(fresh.userId, newHash, newSalt, nowIso);

            UserEntity updated = db.userDao().getById(fresh.userId);
            if (updated == null) {
                throw new IllegalStateException("Akun Master hilang setelah pembaruan PIN.");
            }
            enqueueSyncIfPro(updated.storeId, "users", updated.userId, PosConstants.SyncOperation.UPSERT, updated, nowIso);
            return updated;
        });
    }

    /** Memperbarui profil toko (khusus Master) secara ACID + antrekan outbox sync pada Plan PRO. */
    @NonNull
    public StoreEntity updateStoreProfile(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String storeId,
            @NonNull String storeName,
            @Nullable String address,
            @Nullable String phone,
            int minStockDefault,
            @Nullable String deviceCode) {
        String cleanName = storeName.trim();
        if (cleanName.length() < 2) {
            throw new PosValidationException("Nama toko minimal 2 karakter.");
        }
        if (minStockDefault < 0) {
            throw new PosValidationException("Ambang stok minimal tidak boleh negatif.");
        }
        String cleanDev = CurrencyFormatter.sanitizeDeviceCode(deviceCode);

        return db.runInTransaction(() -> {
            assertActiveMasterInDb(actorUserId, actorRole, storeId, "mengubah profil toko");
            StoreEntity fresh = db.storeDao().getById(storeId);
            if (fresh == null) {
                throw new PosValidationException("Data toko tidak ditemukan.");
            }
            String nowIso = timeProvider.nowUtcIso8601();
            fresh.storeName = cleanName;
            fresh.address = address == null ? "" : address.trim();
            fresh.phone = phone == null ? "" : phone.trim();
            fresh.minStockDefault = minStockDefault;
            fresh.deviceCode = cleanDev;
            fresh.updatedAt = nowIso;
            db.storeDao().update(fresh);
            enqueueSyncIfPro(storeId, "stores", fresh.storeId, PosConstants.SyncOperation.UPSERT, fresh, nowIso);
            return fresh;
        });
    }

    /** Memperbarui template struk (58mm/80mm, header/footer, tampilkan logo) secara ACID + sync PRO. */
    @NonNull
    public StoreEntity updateReceiptTemplate(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String storeId,
            int paperSize,
            @Nullable String receiptHeader,
            @Nullable String receiptFooter,
            boolean showLogo) {
        int safePaper = (paperSize == PosConstants.PAPER_SIZE_80MM)
                ? PosConstants.PAPER_SIZE_80MM : PosConstants.PAPER_SIZE_58MM;

        return db.runInTransaction(() -> {
            assertActiveMasterInDb(actorUserId, actorRole, storeId, "mengubah template struk");
            StoreEntity fresh = db.storeDao().getById(storeId);
            if (fresh == null) {
                throw new PosValidationException("Data toko tidak ditemukan.");
            }
            String nowIso = timeProvider.nowUtcIso8601();
            fresh.paperSize = safePaper;
            fresh.receiptHeader = receiptHeader == null ? "" : receiptHeader.trim();
            fresh.receiptFooter = receiptFooter == null ? "" : receiptFooter.trim();
            fresh.updatedAt = nowIso;
            db.storeDao().update(fresh);
            db.localSettingDao().upsert(new LocalSettingEntity(
                    PosConstants.LocalSettingKeys.RECEIPT_SHOW_LOGO,
                    String.valueOf(showLogo),
                    nowIso));
            enqueueSyncIfPro(storeId, "stores", fresh.storeId, PosConstants.SyncOperation.UPSERT, fresh, nowIso);
            return fresh;
        });
    }

    /** Memperbarui path gambar Logo atau QRIS Statis (lokal persisten) secara ACID + sync PRO. */
    @NonNull
    public StoreEntity updateStoreMediaPath(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String storeId,
            @Nullable String logoPath,
            @Nullable String qrisImagePath) {
        return db.runInTransaction(() -> {
            assertActiveMasterInDb(actorUserId, actorRole, storeId, "mengubah media toko");
            StoreEntity fresh = db.storeDao().getById(storeId);
            if (fresh == null) {
                throw new PosValidationException("Data toko tidak ditemukan.");
            }
            String nowIso = timeProvider.nowUtcIso8601();
            if (logoPath != null) fresh.logoPath = logoPath;
            if (qrisImagePath != null) fresh.qrisImagePath = qrisImagePath;
            fresh.updatedAt = nowIso;
            db.storeDao().update(fresh);
            enqueueSyncIfPro(storeId, "stores", fresh.storeId, PosConstants.SyncOperation.UPSERT, fresh, nowIso);
            return fresh;
        });
    }

    @NonNull
    public CashierHistorySummary getCashierHistorySummary(
            @NonNull String actorRole,
            @NonNull String cashierUserId) {
        RbacGuard.assertMasterAccess(actorRole, "memeriksa riwayat Kasir");
        return new CashierHistorySummary(
                db.transactionDao().countByUserInvolvement(cashierUserId),
                db.kasbonDao().countPaymentsReceivedByUser(cashierUserId),
                db.stockLogDao().countByActor(cashierUserId));
    }

    /** Menghapus akun Kasir secara permanen dengan verifikasi akun Master aktif & kepemilikan toko di DB. */
    public void deleteCashierAccount(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String storeId,
            @NonNull String cashierUserId) {
        db.runInTransaction(() -> {
            assertActiveMasterInDb(actorUserId, actorRole, storeId, "menghapus akun Kasir");
            deleteCashierInsideTx(storeId, cashierUserId);
        });
    }

    /**
     * Menghapus akun Kasir secara permanen HANYA jika belum memiliki riwayat transaksi,
     * cicilan kasbon, atau log audit agar FK & laporan laba tetap utuh 100%.
     */
    public void deleteCashierAccount(@NonNull String actorRole, @NonNull String cashierUserId) {
        RbacGuard.assertMasterAccess(actorRole, "menghapus akun Kasir");
        db.runInTransaction(() -> deleteCashierInsideTx(null, cashierUserId));
    }

    private void deleteCashierInsideTx(@Nullable String requiredStoreId, @NonNull String cashierUserId) {
        UserEntity existing = db.userDao().getById(cashierUserId);
        if (existing == null
                || !PosConstants.UserRole.KASIR.equals(existing.role)
                || (requiredStoreId != null && !requiredStoreId.equals(existing.storeId))) {
            throw new PosValidationException("Akun Kasir tidak ditemukan pada toko ini.");
        }
        CashierHistorySummary summary = new CashierHistorySummary(
                db.transactionDao().countByUserInvolvement(cashierUserId),
                db.kasbonDao().countPaymentsReceivedByUser(cashierUserId),
                db.stockLogDao().countByActor(cashierUserId));
        if (summary.hasHistory()) {
            throw new PosValidationException(
                    "Akun kasir \"" + existing.fullName + "\" sudah memiliki riwayat sehingga tidak dapat dihapus permanen. "
                            + "Gunakan opsi Nonaktifkan agar laporan tetap utuh.");
        }
        if (requiredStoreId != null) {
            db.userDao().deleteCashierForStore(requiredStoreId, cashierUserId);
        } else {
            db.userDao().deleteCashierById(cashierUserId);
        }
    }

    public void setCashierActive(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String storeId,
            @NonNull String cashierUserId,
            boolean isActive) {
        db.runInTransaction(() -> {
            assertActiveMasterInDb(actorUserId, actorRole, storeId, "mengubah status akun Kasir");
            setCashierActiveInsideTx(storeId, cashierUserId, isActive);
        });
    }

    public void setCashierActive(
            @NonNull String actorRole,
            @NonNull String cashierUserId,
            boolean isActive) {
        RbacGuard.assertMasterAccess(actorRole, "mengubah status akun Kasir");
        db.runInTransaction(() -> setCashierActiveInsideTx(null, cashierUserId, isActive));
    }

    private void setCashierActiveInsideTx(
            @Nullable String requiredStoreId,
            @NonNull String cashierUserId,
            boolean isActive) {
        UserEntity existing = db.userDao().getById(cashierUserId);
        if (existing == null
                || !PosConstants.UserRole.KASIR.equals(existing.role)
                || (requiredStoreId != null && !requiredStoreId.equals(existing.storeId))) {
            throw new PosValidationException("Akun Kasir tidak ditemukan pada toko ini.");
        }
        String nowIso = timeProvider.nowUtcIso8601();
        if (requiredStoreId != null) {
            db.userDao().setCashierActiveForStore(requiredStoreId, cashierUserId, isActive, nowIso);
        } else {
            db.userDao().setCashierActive(cashierUserId, isActive, nowIso);
        }
        UserEntity updated = db.userDao().getById(cashierUserId);
        if (updated != null && PosConstants.UserRole.KASIR.equals(updated.role)) {
            enqueueSyncIfPro(updated.storeId, "users", updated.userId, PosConstants.SyncOperation.UPSERT, updated, nowIso);
        }
    }

    private void enqueueSyncIfPro(
            @NonNull String storeId,
            @NonNull String entityType,
            @NonNull String entityId,
            @NonNull String operation,
            @NonNull Object payload,
            @NonNull String nowIso) {
        StoreEntity store = db.storeDao().getById(storeId);
        if (store != null && PosConstants.PlanType.PRO.equals(store.planType)) {
            SyncQueueEntity q = new SyncQueueEntity(
                    UuidGenerator.nextUuidV4(), entityType, entityId, operation, gson.toJson(payload));
            q.createdAt = nowIso;
            db.syncQueueDao().insert(q);
        }
    }

    private void assertActiveMasterInDb(
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String storeId,
            @NonNull String action) {
        RbacGuard.assertMasterAccess(actorRole, action);
        UserEntity actor = db.userDao().getById(actorUserId);
        if (actor == null || !actor.isActive || !storeId.equals(actor.storeId)) {
            throw new PosValidationException("Akun Master aktif tidak ditemukan pada toko ini.");
        }
        RbacGuard.assertMasterAccess(actor.role, action);
    }
}
