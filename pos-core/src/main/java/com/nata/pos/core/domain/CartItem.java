package com.nata.pos.core.domain;

import androidx.annotation.NonNull;

import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.util.UnitConverter;

/** Satu baris item keranjang POS (mengikat produk + satuan terpilih). */
public final class CartItem {
    @NonNull
    public final ProductEntity product;
    @NonNull
    public final ProductUnitEntity unit;
    public final int qty;
    public final long itemDiscount;

    public CartItem(
            @NonNull ProductEntity product,
            @NonNull ProductUnitEntity unit,
            int qty,
            long itemDiscount) {
        if (qty < 1) {
            throw new IllegalArgumentException("Jumlah item keranjang minimal 1");
        }
        if (itemDiscount < 0L) {
            throw new IllegalArgumentException("Diskon item tidak boleh negatif");
        }
        this.product = product;
        this.unit = unit;
        this.qty = qty;
        this.itemDiscount = itemDiscount;
    }

    public CartItem(@NonNull ProductEntity product, @NonNull ProductUnitEntity unit, int qty) {
        this(product, unit, qty, 0L);
    }

    /** Kunci unik gabungan produk + satuan agar kasir bisa menjual mis. 1 Dus + 2 Botol. */
    @NonNull
    public String getKey() {
        return product.productId + "::" + unit.unitId;
    }

    public int getBaseUnitsUsed() {
        return UnitConverter.toBaseUnits(qty, unit.conversionQty);
    }

    public long getGrossSubtotal() {
        return Math.multiplyExact((long) qty, unit.unitPrice);
    }

    public long getLineSubtotal() {
        return UnitConverter.calculateLineSubtotal(qty, unit.unitPrice, itemDiscount);
    }

    public long getUnitHppSnapshot() {
        return UnitConverter.calculateUnitHpp(product.costPrice, unit.conversionQty);
    }

    @NonNull
    public CartItem withQty(int nextQty, long nextItemDiscount) {
        return new CartItem(product, unit, nextQty, nextItemDiscount);
    }
}
