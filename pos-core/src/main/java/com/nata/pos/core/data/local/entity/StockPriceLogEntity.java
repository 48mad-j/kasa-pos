package com.nata.pos.core.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.nata.pos.core.constants.PosConstants;

/**
 * Tabel 9: {@code stock_price_logs} — Audit log penuh (BR-02) untuk setiap mutasi
 * harga & stok oleh Master maupun Kasir beserta {@code stock_delta}.
 */
@Entity(
        tableName = "stock_price_logs",
        foreignKeys = {
            @ForeignKey(
                    entity = StoreEntity.class,
                    parentColumns = "store_id",
                    childColumns = "store_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(
                    entity = ProductEntity.class,
                    parentColumns = "product_id",
                    childColumns = "product_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(
                    entity = UserEntity.class,
                    parentColumns = "user_id",
                    childColumns = "actor_user_id",
                    onDelete = ForeignKey.RESTRICT)
        },
        indices = {
            @Index(name = "idx_logs_store_action_date", value = {"store_id", "action_type", "created_at"}),
            @Index(name = "idx_logs_product", value = {"product_id"}),
            @Index(name = "idx_logs_actor", value = {"actor_user_id"})
        })
public class StockPriceLogEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "log_id")
    public String logId = "";

    @NonNull
    @ColumnInfo(name = "store_id")
    public String storeId = "";

    @NonNull
    @ColumnInfo(name = "product_id")
    public String productId = "";

    @NonNull
    @ColumnInfo(name = "actor_user_id")
    public String actorUserId = "";

    @NonNull
    @ColumnInfo(name = "actor_role")
    public String actorRole = "";

    @NonNull
    @ColumnInfo(name = "action_type")
    public String actionType = "";

    @ColumnInfo(name = "stock_delta")
    public int stockDelta = 0;

    @ColumnInfo(name = "old_value")
    public long oldValue = 0L;

    @ColumnInfo(name = "new_value")
    public long newValue = 0L;

    @NonNull
    @ColumnInfo(name = "note")
    public String note = "";

    @NonNull
    @ColumnInfo(name = "created_at")
    public String createdAt = "";

    @NonNull
    @ColumnInfo(name = "sync_status")
    public String syncStatus = PosConstants.SyncStatus.SYNCED;

    public StockPriceLogEntity() {}

    @Ignore
    public StockPriceLogEntity(
            @NonNull String logId,
            @NonNull String storeId,
            @NonNull String productId,
            @NonNull String actorUserId,
            @NonNull String actorRole,
            @NonNull String actionType) {
        this.logId = logId;
        this.storeId = storeId;
        this.productId = productId;
        this.actorUserId = actorUserId;
        this.actorRole = actorRole;
        this.actionType = actionType;
    }
}
