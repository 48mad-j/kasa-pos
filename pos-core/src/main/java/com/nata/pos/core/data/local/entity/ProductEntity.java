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
 * Tabel 3: {@code products} — Katalog barang ({@code long} Rupiah, {@code int} stok satuan dasar,
 * soft-delete via {@code is_archived}, terindeks otomatis ke FTS4 {@code products_fts}).
 */
@Entity(
        tableName = "products",
        foreignKeys = {
            @ForeignKey(
                    entity = StoreEntity.class,
                    parentColumns = "store_id",
                    childColumns = "store_id",
                    onDelete = ForeignKey.RESTRICT)
        },
        indices = {
            @Index(name = "idx_products_store_archived", value = {"store_id", "is_archived", "name"})
        })
public class ProductEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "product_id")
    public String productId = "";

    @NonNull
    @ColumnInfo(name = "store_id")
    public String storeId = "";

    @Nullable
    @ColumnInfo(name = "barcode")
    public String barcode;

    @NonNull
    @ColumnInfo(name = "name")
    public String name = "";

    @NonNull
    @ColumnInfo(name = "category")
    public String category = "Umum";

    @NonNull
    @ColumnInfo(name = "base_unit")
    public String baseUnit = "Pcs";

    @ColumnInfo(name = "cost_price")
    public long costPrice;

    @ColumnInfo(name = "sell_price")
    public long sellPrice;

    @ColumnInfo(name = "stock_qty")
    public int stockQty = 0;

    @ColumnInfo(name = "min_stock")
    public int minStock = PosConstants.DEFAULT_MIN_STOCK;

    @Nullable
    @ColumnInfo(name = "expired_date")
    public String expiredDate;

    @Nullable
    @ColumnInfo(name = "photo_path")
    public String photoPath;

    @ColumnInfo(name = "is_archived")
    public boolean isArchived = false;

    @Nullable
    @ColumnInfo(name = "archived_at")
    public String archivedAt;

    @NonNull
    @ColumnInfo(name = "sync_status")
    public String syncStatus = PosConstants.SyncStatus.SYNCED;

    @NonNull
    @ColumnInfo(name = "updated_at")
    public String updatedAt = "";

    public ProductEntity() {}

    @Ignore
    public ProductEntity(
            @NonNull String productId,
            @NonNull String storeId,
            @NonNull String name,
            long costPrice,
            long sellPrice) {
        this.productId = productId;
        this.storeId = storeId;
        this.name = name;
        this.costPrice = costPrice;
        this.sellPrice = sellPrice;
    }
}
