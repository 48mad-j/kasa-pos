package com.nata.pos.core.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Tabel 6: {@code transaction_items} — Rincian item penjualan dengan HPP & Price Snapshot
 * agar perubahan harga di masa depan tidak pernah merusak laporan laba historis.
 */
@Entity(
        tableName = "transaction_items",
        foreignKeys = {
            @ForeignKey(
                    entity = TransactionEntity.class,
                    parentColumns = "trx_id",
                    childColumns = "trx_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(
                    entity = ProductEntity.class,
                    parentColumns = "product_id",
                    childColumns = "product_id",
                    onDelete = ForeignKey.RESTRICT)
        },
        indices = {
            @Index(name = "idx_trx_items_trx", value = {"trx_id"}),
            @Index(name = "idx_trx_items_product", value = {"product_id"})
        })
public class TransactionItemEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "item_id")
    public String itemId = "";

    @NonNull
    @ColumnInfo(name = "trx_id")
    public String trxId = "";

    @NonNull
    @ColumnInfo(name = "product_id")
    public String productId = "";

    @NonNull
    @ColumnInfo(name = "product_name_snapshot")
    public String productNameSnapshot = "";

    @NonNull
    @ColumnInfo(name = "unit_name_snapshot")
    public String unitNameSnapshot = "";

    @ColumnInfo(name = "conversion_qty_snapshot")
    public int conversionQtySnapshot;

    @ColumnInfo(name = "qty")
    public int qty;

    @ColumnInfo(name = "sell_price_snapshot")
    public long sellPriceSnapshot;

    @ColumnInfo(name = "cost_price_snapshot")
    public long costPriceSnapshot;

    @ColumnInfo(name = "item_discount")
    public long itemDiscount = 0L;

    @ColumnInfo(name = "line_subtotal")
    public long lineSubtotal;

    public TransactionItemEntity() {}

    @Ignore
    public TransactionItemEntity(
            @NonNull String itemId,
            @NonNull String trxId,
            @NonNull String productId,
            @NonNull String productNameSnapshot,
            @NonNull String unitNameSnapshot,
            int conversionQtySnapshot,
            int qty,
            long sellPriceSnapshot,
            long costPriceSnapshot,
            long itemDiscount,
            long lineSubtotal) {
        this.itemId = itemId;
        this.trxId = trxId;
        this.productId = productId;
        this.productNameSnapshot = productNameSnapshot;
        this.unitNameSnapshot = unitNameSnapshot;
        this.conversionQtySnapshot = conversionQtySnapshot;
        this.qty = qty;
        this.sellPriceSnapshot = sellPriceSnapshot;
        this.costPriceSnapshot = costPriceSnapshot;
        this.itemDiscount = itemDiscount;
        this.lineSubtotal = lineSubtotal;
    }
}
