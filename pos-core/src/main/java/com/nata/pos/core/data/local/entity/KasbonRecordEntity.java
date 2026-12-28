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
 * Tabel 7: {@code kasbon_records} — Buku piutang pelanggan (relasi 1-ke-1 dengan transaksi).
 */
@Entity(
        tableName = "kasbon_records",
        foreignKeys = {
            @ForeignKey(
                    entity = StoreEntity.class,
                    parentColumns = "store_id",
                    childColumns = "store_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(
                    entity = TransactionEntity.class,
                    parentColumns = "trx_id",
                    childColumns = "trx_id",
                    onDelete = ForeignKey.RESTRICT)
        },
        indices = {
            @Index(name = "idx_kasbon_trx_unique", value = {"trx_id"}, unique = true),
            @Index(name = "idx_kasbon_store_status", value = {"store_id", "status", "updated_at"})
        })
public class KasbonRecordEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "kasbon_id")
    public String kasbonId = "";

    @NonNull
    @ColumnInfo(name = "store_id")
    public String storeId = "";

    @NonNull
    @ColumnInfo(name = "trx_id")
    public String trxId = "";

    @NonNull
    @ColumnInfo(name = "customer_name")
    public String customerName = "";

    @Nullable
    @ColumnInfo(name = "customer_phone")
    public String customerPhone;

    @Nullable
    @ColumnInfo(name = "customer_address")
    public String customerAddress;

    @ColumnInfo(name = "total_debt")
    public long totalDebt;

    @ColumnInfo(name = "paid_debt")
    public long paidDebt = 0L;

    @NonNull
    @ColumnInfo(name = "status")
    public String status = PosConstants.KasbonStatus.BELUM_LUNAS;

    @NonNull
    @ColumnInfo(name = "sync_status")
    public String syncStatus = PosConstants.SyncStatus.SYNCED;

    @NonNull
    @ColumnInfo(name = "updated_at")
    public String updatedAt = "";

    public KasbonRecordEntity() {}

    @Ignore
    public KasbonRecordEntity(
            @NonNull String kasbonId,
            @NonNull String storeId,
            @NonNull String trxId,
            @NonNull String customerName,
            long totalDebt) {
        this.kasbonId = kasbonId;
        this.storeId = storeId;
        this.trxId = trxId;
        this.customerName = customerName;
        this.totalDebt = totalDebt;
    }
}
