package com.nata.pos.core.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.nata.pos.core.constants.PosConstants;

/**
 * Tabel 8: {@code kasbon_payments} — Riwayat pembayaran cicilan kasbon pelanggan.
 */
@Entity(
        tableName = "kasbon_payments",
        foreignKeys = {
            @ForeignKey(
                    entity = KasbonRecordEntity.class,
                    parentColumns = "kasbon_id",
                    childColumns = "kasbon_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(
                    entity = StoreEntity.class,
                    parentColumns = "store_id",
                    childColumns = "store_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(
                    entity = UserEntity.class,
                    parentColumns = "user_id",
                    childColumns = "received_by_user_id",
                    onDelete = ForeignKey.RESTRICT)
        },
        indices = {
            @Index(name = "idx_kasbon_pay_kasbon", value = {"kasbon_id", "paid_at"}),
            @Index(name = "idx_kasbon_pay_store", value = {"store_id"}),
            @Index(name = "idx_kasbon_pay_receiver", value = {"received_by_user_id"})
        })
public class KasbonPaymentEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "payment_id")
    public String paymentId = "";

    @NonNull
    @ColumnInfo(name = "kasbon_id")
    public String kasbonId = "";

    @NonNull
    @ColumnInfo(name = "store_id")
    public String storeId = "";

    @ColumnInfo(name = "amount")
    public long amount;

    @NonNull
    @ColumnInfo(name = "payment_method")
    public String paymentMethod = "";

    @NonNull
    @ColumnInfo(name = "received_by_user_id")
    public String receivedByUserId = "";

    @NonNull
    @ColumnInfo(name = "paid_at")
    public String paidAt = "";

    @Nullable
    @ColumnInfo(name = "note")
    public String note;

    @NonNull
    @ColumnInfo(name = "sync_status")
    public String syncStatus = PosConstants.SyncStatus.SYNCED;

    public KasbonPaymentEntity() {}

    @Ignore
    public KasbonPaymentEntity(
            @NonNull String paymentId,
            @NonNull String kasbonId,
            @NonNull String storeId,
            long amount,
            @NonNull String paymentMethod,
            @NonNull String receivedByUserId) {
        this.paymentId = paymentId;
        this.kasbonId = kasbonId;
        this.storeId = storeId;
        this.amount = amount;
        this.paymentMethod = paymentMethod;
        this.receivedByUserId = receivedByUserId;
    }
}
