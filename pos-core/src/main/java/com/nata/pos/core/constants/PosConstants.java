package com.nata.pos.core.constants;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Konstanta domain bisnis POS yang mengunci aturan SRS & ERD NATA POS
 * (porting 1-ke-1 dari {@code app_constants.dart}).
 */
public final class PosConstants {
    private PosConstants() {}

    public static final String APP_NAME = "NATA POS";

    // Aturan PIN & Keamanan (BR-01)
    public static final int PIN_LENGTH = 4;
    public static final int MAX_FAILED_PIN_ATTEMPTS = 5;
    public static final long PIN_LOCKOUT_DURATION_MS = 30_000L;
    public static final int PIN_LOCKOUT_DURATION_SECONDS = 30;

    // Aturan Transaksi & Scanner (FR-05)
    public static final long BARCODE_SCAN_DEBOUNCE_MS = 2_000L;
    public static final int MIN_VOID_REASON_LENGTH = 5;
    public static final int DEFAULT_MIN_STOCK = 5;
    public static final int PAPER_SIZE_58MM = 58;
    public static final int PAPER_SIZE_80MM = 80;

    // Breakpoint Responsif Adaptif
    public static final float TABLET_BREAKPOINT_DP = 600f;
    public static final float MIN_TOUCH_TARGET_DP = 48f;

    public static final class PlanType {
        private PlanType() {}
        public static final String FREE = "FREE";
        public static final String PRO = "PRO";
        public static final List<String> VALUES =
                Collections.unmodifiableList(Arrays.asList(FREE, PRO));
    }

    public static final class UserRole {
        private UserRole() {}
        public static final String MASTER = "MASTER";
        public static final String KASIR = "KASIR";
        public static final List<String> VALUES =
                Collections.unmodifiableList(Arrays.asList(MASTER, KASIR));
    }

    public static final class PaymentMethod {
        private PaymentMethod() {}
        public static final String TUNAI = "TUNAI";
        public static final String TRANSFER = "TRANSFER";
        public static final String QRIS = "QRIS";
        public static final String KASBON = "KASBON";
        public static final List<String> ALL_VALUES =
                Collections.unmodifiableList(Arrays.asList(TUNAI, TRANSFER, QRIS, KASBON));
        public static final List<String> KASBON_PAYMENT_VALUES =
                Collections.unmodifiableList(Arrays.asList(TUNAI, TRANSFER, QRIS));
    }

    public static final class TransactionStatus {
        private TransactionStatus() {}
        public static final String COMPLETED = "COMPLETED";
        public static final String VOID = "VOID";
        public static final List<String> VALUES =
                Collections.unmodifiableList(Arrays.asList(COMPLETED, VOID));
    }

    public static final class KasbonStatus {
        private KasbonStatus() {}
        public static final String BELUM_LUNAS = "BELUM_LUNAS";
        public static final String LUNAS = "LUNAS";
        public static final String VOID = "VOID";
        public static final List<String> VALUES =
                Collections.unmodifiableList(Arrays.asList(BELUM_LUNAS, LUNAS, VOID));
    }

    public static final class StockActionType {
        private StockActionType() {}
        public static final String RESTOCK = "RESTOCK";
        public static final String PRICE_UPDATE = "PRICE_UPDATE";
        public static final String RETUR = "RETUR";
        public static final String SALE = "SALE";
        public static final String VOID_RESTORE = "VOID_RESTORE";
        public static final List<String> VALUES =
                Collections.unmodifiableList(
                        Arrays.asList(RESTOCK, PRICE_UPDATE, RETUR, SALE, VOID_RESTORE));
    }

    public static final class SyncStatus {
        private SyncStatus() {}
        public static final String SYNCED = "SYNCED";
        public static final String PENDING = "PENDING";
        public static final String FAILED = "FAILED";
    }

    public static final class SyncOperation {
        private SyncOperation() {}
        public static final String UPSERT = "UPSERT";
        public static final String DELTA = "DELTA";
        public static final List<String> VALUES =
                Collections.unmodifiableList(Arrays.asList(UPSERT, DELTA));
    }

    public static final class SyncQueueStatus {
        private SyncQueueStatus() {}
        public static final String PENDING = "PENDING";
        public static final String SYNCING = "SYNCING";
        public static final String FAILED = "FAILED";
        public static final List<String> VALUES =
                Collections.unmodifiableList(Arrays.asList(PENDING, SYNCING, FAILED));
    }

    public static final class LocalSettingKeys {
        private LocalSettingKeys() {}
        public static final String DEVICE_ID = "device_id";
        public static final String RECOVERY_QUESTION = "recovery_question";
        public static final String RECOVERY_ANSWER_HASH = "recovery_answer_hash";
        public static final String RECOVERY_ANSWER_SALT = "recovery_answer_salt";
        public static final String RECOVERY_FAILED_ATTEMPTS = "recovery_failed_attempts";
        public static final String RECOVERY_LOCKED_UNTIL = "recovery_locked_until";
        public static final String RECEIPT_SHOW_LOGO = "receipt_show_logo";
        public static final String SAVED_PRINTER_NAME = "saved_printer_name";
        public static final String SAVED_PRINTER_MAC = "saved_printer_mac";
        public static final String LAST_SYNC_AT = "last_sync_at";
        public static final String APP_LOCK_ENABLED = "app_lock_enabled";
        public static final String BIOMETRIC_ENABLED = "biometric_enabled";
    }
}
