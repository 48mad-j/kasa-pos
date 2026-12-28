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
 * Tabel 5: {@code transactions} — Header transaksi penjualan (dilarang hard-delete;
 * pembatalan hanya mengubah status menjadi {@code VOID} oleh Role Master).
 */
@Entity(
        tableName = "transactions",
        foreignKeys = {
            @ForeignKey(
                    entity = StoreEntity.class,
                    parentColumns = "store_id",
                    childColumns = "store_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(
                    entity = UserEntity.class,
                    parentColumns = "user_id",
                    childColumns = "cashier_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(
                    entity = UserEntity.class,
                    parentColumns = "user_id",
                    childColumns = "void_by_user_id",
                    onDelete = ForeignKey.RESTRICT)
        },
        indices = {
            @Index(name = "idx_trx_store_invoice_unique", value = {"store_id", "invoice_no"}, unique = true),
            @Index(name = "idx_trx_store_date", value = {"store_id", "trx_date", "status"}),
            @Index(name = "idx_trx_cashier", value = {"cashier_id"}),
            @Index(name = "idx_trx_void_by", value = {"void_by_user_id"})
        })
public class TransactionEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "trx_id")
    public String trxId = "";

    @NonNull
    @ColumnInfo(name = "store_id")
    public String storeId = "";

    @NonNull
    @ColumnInfo(name = "invoice_no")
    public String invoiceNo = "";

    @NonNull
    @ColumnInfo(name = "cashier_id")
    public String cashierId = "";

    @NonNull
    @ColumnInfo(name = "trx_date")
    public String trxDate = "";

    @ColumnInfo(name = "subtotal")
    public long subtotal;

    @ColumnInfo(name = "discount_amount")
    public long discountAmount = 0L;

    @ColumnInfo(name = "total_amount")
    public long totalAmount;

    @ColumnInfo(name = "paid_amount")
    public long paidAmount;

    @ColumnInfo(name = "change_amount")
    public long changeAmount = 0L;

    @NonNull
    @ColumnInfo(name = "payment_method")
    public String paymentMethod = "";

    @NonNull
    @ColumnInfo(name = "status")
    public String status = PosConstants.TransactionStatus.COMPLETED;

    @Nullable
    @ColumnInfo(name = "void_reason")
    public String voidReason;

    @Nullable
    @ColumnInfo(name = "void_by_user_id")
    public String voidByUserId;

    @Nullable
    @ColumnInfo(name = "void_at")
    public String voidAt;

    @NonNull
    @ColumnInfo(name = "sync_status")
    public String syncStatus = PosConstants.SyncStatus.SYNCED;

    @NonNull
    @ColumnInfo(name = "updated_at")
    public String updatedAt = "";

    public TransactionEntity() {}

    @Ignore
    public TransactionEntity(
            @NonNull String trxId,
            @NonNull String storeId,
            @NonNull String invoiceNo,
            @NonNull String cashierId,
            @NonNull String trxDate,
            long subtotal,
            long totalAmount,
            long paidAmount,
            @NonNull String paymentMethod) {
        this.trxId = trxId;
        this.storeId = storeId;
        this.invoiceNo = invoiceNo;
        this.cashierId = cashierId;
        this.trxDate = trxDate;
        this.subtotal = subtotal;
        this.totalAmount = totalAmount;
        this.paidAmount = paidAmount;
        this.paymentMethod = paymentMethod;
    }
}
