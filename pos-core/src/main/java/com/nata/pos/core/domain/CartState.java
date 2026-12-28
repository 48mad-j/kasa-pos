package com.nata.pos.core.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** State immutable keranjang belanja POS (seluruh nominal {@code long} Rupiah, non-negatif). */
public final class CartState {
    @NonNull
    public final List<CartItem> items;
    public final long orderDiscount;

    public CartState() {
        this(Collections.emptyList(), 0L);
    }

    public CartState(@NonNull List<CartItem> items, long orderDiscount) {
        if (orderDiscount < 0L) {
            throw new IllegalArgumentException("Diskon nota tidak boleh negatif");
        }
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.orderDiscount = orderDiscount;
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public int getTotalQty() {
        int sum = 0;
        for (CartItem item : items) {
            sum = Math.addExact(sum, item.qty);
        }
        return sum;
    }

    public long getSubtotal() {
        long sum = 0L;
        for (CartItem item : items) {
            sum = Math.addExact(sum, item.getLineSubtotal());
        }
        return sum;
    }

    public long getTotalItemDiscounts() {
        long sum = 0L;
        for (CartItem item : items) {
            sum = Math.addExact(sum, item.itemDiscount);
        }
        return sum;
    }

    public long getTotalDiscounts() {
        return Math.addExact(getTotalItemDiscounts(), orderDiscount);
    }

    public long getTotalAmount() {
        long total = getSubtotal() - orderDiscount;
        return Math.max(0L, total);
    }

    public int baseUnitsInCartForProduct(@NonNull String productId) {
        int sum = 0;
        for (CartItem item : items) {
            if (productId.equals(item.product.productId)) {
                sum = Math.addExact(sum, item.getBaseUnitsUsed());
            }
        }
        return sum;
    }

    public int totalQtyForProduct(@NonNull String productId) {
        int sum = 0;
        for (CartItem item : items) {
            if (productId.equals(item.product.productId)) {
                sum = Math.addExact(sum, item.qty);
            }
        }
        return sum;
    }

    @Nullable
    public CartItem findByKey(@NonNull String key) {
        for (CartItem item : items) {
            if (key.equals(item.getKey())) {
                return item;
            }
        }
        return null;
    }
}
