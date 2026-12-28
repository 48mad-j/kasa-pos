package com.nata.pos.core.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Tabel 4: {@code product_units} — Konversi multi-satuan (Pcs / Renceng / Paket / Dus).
 */
@Entity(
        tableName = "product_units",
        foreignKeys = {
            @ForeignKey(
                    entity = ProductEntity.class,
                    parentColumns = "product_id",
                    childColumns = "product_id",
                    onDelete = ForeignKey.CASCADE)
        },
        indices = {
            @Index(name = "idx_product_units_product", value = {"product_id"})
        })
public class ProductUnitEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "unit_id")
    public String unitId = "";

    @NonNull
    @ColumnInfo(name = "product_id")
    public String productId = "";

    @NonNull
    @ColumnInfo(name = "unit_name")
    public String unitName = "";

    @ColumnInfo(name = "conversion_qty")
    public int conversionQty;

    @ColumnInfo(name = "unit_price")
    public long unitPrice;

    @ColumnInfo(name = "is_base")
    public boolean isBase = false;

    @NonNull
    @ColumnInfo(name = "updated_at")
    public String updatedAt = "";

    public ProductUnitEntity() {}

    @Ignore
    public ProductUnitEntity(
            @NonNull String unitId,
            @NonNull String productId,
            @NonNull String unitName,
            int conversionQty,
            long unitPrice,
            boolean isBase) {
        this.unitId = unitId;
        this.productId = productId;
        this.unitName = unitName;
        this.conversionQty = conversionQty;
        this.unitPrice = unitPrice;
        this.isBase = isBase;
    }
}
