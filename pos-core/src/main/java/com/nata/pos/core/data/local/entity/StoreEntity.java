package com.nata.pos.core.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

import com.nata.pos.core.constants.PosConstants;

/**
 * Tabel 1: {@code stores} — Profil toko, paket langganan, dan konfigurasi struk/perangkat.
 */
@Entity(tableName = "stores")
public class StoreEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "store_id")
    public String storeId = "";

    @NonNull
    @ColumnInfo(name = "store_name")
    public String storeName = "";

    @NonNull
    @ColumnInfo(name = "address")
    public String address = "";

    @NonNull
    @ColumnInfo(name = "phone")
    public String phone = "";

    @Nullable
    @ColumnInfo(name = "logo_path")
    public String logoPath;

    @Nullable
    @ColumnInfo(name = "qris_image_path")
    public String qrisImagePath;

    @NonNull
    @ColumnInfo(name = "plan_type")
    public String planType = PosConstants.PlanType.FREE;

    @Nullable
    @ColumnInfo(name = "cloud_account_email")
    public String cloudAccountEmail;

    @NonNull
    @ColumnInfo(name = "receipt_header")
    public String receiptHeader = "";

    @NonNull
    @ColumnInfo(name = "receipt_footer")
    public String receiptFooter = "Terima kasih telah berbelanja!";

    @ColumnInfo(name = "paper_size")
    public int paperSize = PosConstants.PAPER_SIZE_58MM;

    @ColumnInfo(name = "min_stock_default")
    public int minStockDefault = PosConstants.DEFAULT_MIN_STOCK;

    @NonNull
    @ColumnInfo(name = "device_code")
    public String deviceCode = "D1";

    @NonNull
    @ColumnInfo(name = "updated_at")
    public String updatedAt = "";

    public StoreEntity() {}

    @Ignore
    public StoreEntity(@NonNull String storeId, @NonNull String storeName) {
        this.storeId = storeId;
        this.storeName = storeName;
    }
}
