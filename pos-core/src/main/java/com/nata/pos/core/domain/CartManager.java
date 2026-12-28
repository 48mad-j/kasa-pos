package com.nata.pos.core.domain;

import androidx.annotation.NonNull;

import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.UnitConverter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pengelola state keranjang POS (padanan {@code CartNotifier} Riverpod) dengan
 * validasi stok lintas satuan, validasi diskon per-item, dan diskon total nota.
 * Cocok langsung dibungkus ke dalam {@code ViewModel} + {@code MutableLiveData<CartState>}.
 */
public final class CartManager {
    private volatile CartState state = new CartState();

    @NonNull
    public synchronized CartState getState() {
        return state;
    }

    @NonNull
    public synchronized CartMutationResult addItem(
            @NonNull ProductEntity product,
            @NonNull ProductUnitEntity unit,
            int qty) {
        if (qty < 1) {
            return CartMutationResult.fail("Jumlah barang minimal 1.");
        }
        if (!product.productId.equals(unit.productId)) {
            return CartMutationResult.fail("Satuan tidak cocok dengan produk yang dipilih.");
        }
        if (unit.conversionQty < 1 || unit.unitPrice < 0L) {
            return CartMutationResult.fail("Konfigurasi satuan atau harga produk tidak valid.");
        }
        if (product.isArchived) {
            return CartMutationResult.fail(
                    product.name + " sudah diarsipkan dan tidak dapat dijual.");
        }
        if (product.stockQty <= 0) {
            return CartMutationResult.fail(
                    "Stok " + product.name + " habis (0 " + product.baseUnit + ").");
        }

        String key = product.productId + "::" + unit.unitId;
        List<CartItem> updated = new ArrayList<>(state.items);
        int existingIndex = -1;
        for (int i = 0; i < updated.size(); i++) {
            if (key.equals(updated.get(i).getKey())) {
                existingIndex = i;
                break;
            }
        }

        int otherUnitsBase = 0;
        try {
            for (int i = 0; i < updated.size(); i++) {
                CartItem e = updated.get(i);
                if (product.productId.equals(e.product.productId) && i != existingIndex) {
                    otherUnitsBase = Math.addExact(otherUnitsBase, e.getBaseUnitsUsed());
                }
            }
            int nextQty = existingIndex >= 0
                    ? Math.addExact(updated.get(existingIndex).qty, qty)
                    : qty;
            int totalUnitsForLine = UnitConverter.toBaseUnits(nextQty, unit.conversionQty);
            if (Math.addExact(otherUnitsBase, totalUnitsForLine) > product.stockQty) {
                return CartMutationResult.fail(
                        "Stok " + product.name + " tidak mencukupi (tersedia "
                                + product.stockQty + " " + product.baseUnit + ").");
            }

            long nextGross = Math.multiplyExact((long) nextQty, unit.unitPrice);
            long existingDisc = existingIndex >= 0 ? updated.get(existingIndex).itemDiscount : 0L;
            long clampedDisc = Math.max(0L, Math.min(existingDisc, nextGross));
            CartItem resultingItem = new CartItem(product, unit, nextQty, clampedDisc);
            if (existingIndex >= 0) {
                updated.set(existingIndex, resultingItem);
            } else {
                updated.add(resultingItem);
            }

            long nextSubtotal = computeSubtotal(updated);
            long nextOrderDiscount = Math.min(state.orderDiscount, nextSubtotal);
            state = new CartState(updated, nextOrderDiscount);
            return CartMutationResult.ok(resultingItem);
        } catch (ArithmeticException e) {
            return CartMutationResult.fail("Jumlah atau nominal barang melebihi batas perhitungan.");
        }
    }

    @NonNull
    public synchronized CartMutationResult updateItemQty(@NonNull String key, int newQty) {
        int index = -1;
        for (int i = 0; i < state.items.size(); i++) {
            if (key.equals(state.items.get(i).getKey())) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return CartMutationResult.fail("Item tidak ditemukan di keranjang.");
        }
        if (newQty <= 0) {
            removeItem(key);
            return CartMutationResult.ok();
        }

        CartItem existing = state.items.get(index);
        try {
            int otherUnitsBase = 0;
            for (int i = 0; i < state.items.size(); i++) {
                CartItem e = state.items.get(i);
                if (e.product.productId.equals(existing.product.productId) && i != index) {
                    otherUnitsBase = Math.addExact(otherUnitsBase, e.getBaseUnitsUsed());
                }
            }
            int requestedBase = UnitConverter.toBaseUnits(newQty, existing.unit.conversionQty);
            if (Math.addExact(otherUnitsBase, requestedBase) > existing.product.stockQty) {
                return CartMutationResult.fail(
                        "Stok " + existing.product.name + " tidak mencukupi (tersedia "
                                + existing.product.stockQty + " " + existing.product.baseUnit + ").");
            }

            long newGross = Math.multiplyExact((long) newQty, existing.unit.unitPrice);
            long clampedItemDiscount = Math.max(0L, Math.min(existing.itemDiscount, newGross));

            List<CartItem> updated = new ArrayList<>(state.items);
            CartItem nextItem = existing.withQty(newQty, clampedItemDiscount);
            updated.set(index, nextItem);

            long nextSubtotal = computeSubtotal(updated);
            long nextOrderDiscount = Math.min(state.orderDiscount, nextSubtotal);
            state = new CartState(updated, nextOrderDiscount);
            return CartMutationResult.ok(nextItem);
        } catch (ArithmeticException e) {
            return CartMutationResult.fail("Jumlah atau nominal barang melebihi batas perhitungan.");
        }
    }

    @NonNull
    public synchronized CartMutationResult setItemDiscount(@NonNull String key, long discount) {
        int index = -1;
        for (int i = 0; i < state.items.size(); i++) {
            if (key.equals(state.items.get(i).getKey())) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return CartMutationResult.fail("Item tidak ditemukan di keranjang.");
        }
        CartItem existing = state.items.get(index);
        if (discount < 0L) {
            return CartMutationResult.fail("Diskon item tidak boleh bernilai negatif.");
        }
        long gross;
        try {
            gross = existing.getGrossSubtotal();
        } catch (ArithmeticException e) {
            return CartMutationResult.fail("Nominal item melebihi batas perhitungan.");
        }
        if (discount > gross) {
            return CartMutationResult.fail(
                    "Diskon item maksimal " + CurrencyFormatter.formatRupiah(gross) + ".");
        }

        List<CartItem> updated = new ArrayList<>(state.items);
        CartItem nextItem = existing.withQty(existing.qty, discount);
        updated.set(index, nextItem);

        long nextSubtotal = computeSubtotal(updated);
        long nextOrderDiscount = Math.min(state.orderDiscount, nextSubtotal);
        state = new CartState(updated, nextOrderDiscount);
        return CartMutationResult.ok(nextItem);
    }

    @NonNull
    public synchronized CartMutationResult setOrderDiscount(long discount) {
        if (discount < 0L) {
            return CartMutationResult.fail("Diskon nota tidak boleh bernilai negatif.");
        }
        long subtotal = state.getSubtotal();
        if (discount > subtotal) {
            return CartMutationResult.fail(
                    "Diskon nota (" + CurrencyFormatter.formatRupiah(discount)
                            + ") tidak boleh melebihi subtotal ("
                            + CurrencyFormatter.formatRupiah(subtotal) + ").");
        }
        state = new CartState(state.items, discount);
        return CartMutationResult.ok();
    }

    public synchronized void removeItem(@NonNull String key) {
        List<CartItem> updated = new ArrayList<>();
        for (CartItem item : state.items) {
            if (!key.equals(item.getKey())) {
                updated.add(item);
            }
        }
        long nextSubtotal = computeSubtotal(updated);
        long nextOrderDiscount = Math.min(state.orderDiscount, nextSubtotal);
        state = new CartState(updated, nextOrderDiscount);
    }

    public synchronized void clearCart() {
        state = new CartState();
    }

    /**
     * Menyelaraskan item di keranjang dengan snapshot katalog aktif terbaru dari SQLite:
     * - Menghapus item jika produk telah diarsipkan, stok habis, atau satuannya dihapus.
     * - Memperbarui harga/konversi/stok terbaru, menggabungkan kunci duplikat, dan menyesuaikan qty.
     *
     * @return jumlah item yang berubah atau terhapus (0 jika keranjang sudah sinkron)
     */
    public synchronized int reconcileWithCatalog(@NonNull Map<String, ProductWithUnits> activeCatalogById) {
        if (state.items.isEmpty()) return 0;

        int changes = 0;
        List<CartItem> reconciled = new ArrayList<>(state.items.size());
        Map<String, Integer> reconciledIndexByKey = new HashMap<>();
        Map<String, Integer> usedBaseByProduct = new HashMap<>();

        for (CartItem old : state.items) {
            ProductWithUnits fresh = activeCatalogById.get(old.product.productId);
            if (fresh == null || fresh.product.isArchived || fresh.product.stockQty <= 0) {
                changes++;
                continue;
            }
            ProductUnitEntity freshUnit = null;
            for (ProductUnitEntity u : fresh.units) {
                if (u.unitId.equals(old.unit.unitId)) {
                    freshUnit = u;
                    break;
                }
            }
            // Fallback bila base unit diganti ID saat saveProduct(replaceUnits)
            if (freshUnit == null && old.unit.isBase) {
                freshUnit = fresh.getBaseUnitEntry();
            }
            if (freshUnit == null || freshUnit.conversionQty < 1 || freshUnit.unitPrice < 0L) {
                changes++;
                continue;
            }

            int usedBase = usedBaseByProduct.getOrDefault(fresh.product.productId, 0);
            int remainingBase = Math.max(0, fresh.product.stockQty - usedBase);
            int maxQty = UnitConverter.maxSellableUnits(remainingBase, freshUnit.conversionQty);
            if (maxQty <= 0) {
                changes++;
                continue;
            }

            int nextQty = Math.min(old.qty, maxQty);
            long nextGross;
            try {
                nextGross = Math.multiplyExact((long) nextQty, freshUnit.unitPrice);
            } catch (ArithmeticException e) {
                changes++;
                continue;
            }
            long nextItemDisc = Math.max(0L, Math.min(old.itemDiscount, nextGross));

            String resolvedKey = fresh.product.productId + "::" + freshUnit.unitId;
            Integer existingIdx = reconciledIndexByKey.get(resolvedKey);
            if (existingIdx != null) {
                CartItem prev = reconciled.get(existingIdx);
                try {
                    int mergedQty = Math.addExact(prev.qty, nextQty);
                    long mergedGross = Math.multiplyExact((long) mergedQty, freshUnit.unitPrice);
                    long mergedDisc = Math.max(0L, Math.min(Math.addExact(prev.itemDiscount, nextItemDisc), mergedGross));
                    reconciled.set(existingIdx, new CartItem(fresh.product, freshUnit, mergedQty, mergedDisc));
                    usedBaseByProduct.put(
                            fresh.product.productId,
                            Math.addExact(usedBase, UnitConverter.toBaseUnits(nextQty, freshUnit.conversionQty)));
                    changes++;
                } catch (ArithmeticException e) {
                    changes++;
                }
                continue;
            }

            boolean changed = nextQty != old.qty
                    || nextItemDisc != old.itemDiscount
                    || !freshUnit.unitId.equals(old.unit.unitId)
                    || freshUnit.unitPrice != old.unit.unitPrice
                    || freshUnit.conversionQty != old.unit.conversionQty
                    || !freshUnit.unitName.equals(old.unit.unitName)
                    || fresh.product.stockQty != old.product.stockQty
                    || fresh.product.costPrice != old.product.costPrice
                    || !fresh.product.baseUnit.equals(old.product.baseUnit)
                    || !fresh.product.name.equals(old.product.name);
            if (changed) changes++;

            usedBaseByProduct.put(
                    fresh.product.productId,
                    Math.addExact(usedBase, UnitConverter.toBaseUnits(nextQty, freshUnit.conversionQty)));
            reconciledIndexByKey.put(resolvedKey, reconciled.size());
            reconciled.add(new CartItem(fresh.product, freshUnit, nextQty, nextItemDisc));
        }

        if (changes > 0) {
            long nextSubtotal = computeSubtotal(reconciled);
            long nextOrderDiscount = Math.min(state.orderDiscount, nextSubtotal);
            state = new CartState(reconciled, nextOrderDiscount);
        }
        return changes;
    }

    private static long computeSubtotal(List<CartItem> items) {
        long sum = 0L;
        for (CartItem item : items) {
            sum = Math.addExact(sum, item.getLineSubtotal());
        }
        return sum;
    }
}
