package com.nata.pos.core.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Utilitas murni konversi multi-satuan (Pcs / Renceng / Paket / Dus) berbasis
 * bilangan bulat ({@code int}/{@code long}) agar 100% bebas galat floating-point.
 */
public final class UnitConverter {
    private UnitConverter() {}

    public static final class UnitSpec {
        public final String unitName;
        public final int conversionQty;
        public final long unitPrice;
        public final boolean isBase;

        public UnitSpec(@NonNull String unitName, int conversionQty, long unitPrice, boolean isBase) {
            this.unitName = unitName;
            this.conversionQty = conversionQty;
            this.unitPrice = unitPrice;
            this.isBase = isBase;
        }
    }

    /**
     * Mengonversi jumlah penjualan pada satuan terpilih ke satuan dasar ({@code base_unit}).
     * Contoh: 2 Dus (isi 12 Botol) => {@code 2 * 12 = 24} Botol.
     */
    public static int toBaseUnits(int qty, int conversionQty) {
        if (qty < 1) {
            throw new IllegalArgumentException("Jumlah minimal 1");
        }
        if (conversionQty < 1) {
            throw new IllegalArgumentException("Faktor konversi minimal 1");
        }
        return Math.multiplyExact(qty, conversionQty);
    }

    /**
     * Menghitung maksimum satuan grosir yang tersedia dari stok satuan dasar.
     * Contoh: stok 29 Botol, 1 Dus = 12 Botol => maksimal {@code 2} Dus.
     */
    public static int maxSellableUnits(int baseStockQty, int conversionQty) {
        if (conversionQty < 1) {
            throw new IllegalArgumentException("Faktor konversi minimal 1");
        }
        if (baseStockQty <= 0) return 0;
        return baseStockQty / conversionQty;
    }

    /**
     * Menghitung total HPP (modal) untuk satu satuan terpilih.
     * Contoh: HPP 1 Botol = Rp28.000, 1 Dus = 12 Botol => HPP Dus = Rp336.000.
     */
    public static long calculateUnitHpp(long baseCostPrice, int conversionQty) {
        if (baseCostPrice < 0) {
            throw new IllegalArgumentException("HPP dasar tidak boleh negatif");
        }
        if (conversionQty < 1) {
            throw new IllegalArgumentException("Faktor konversi minimal 1");
        }
        return Math.multiplyExact(baseCostPrice, (long) conversionQty);
    }

    /**
     * Menghitung nominal hemat dibanding membeli eceran per satuan dasar.
     */
    public static long calculateSavings(long baseUnitPrice, int conversionQty, long unitPrice) {
        if (baseUnitPrice < 0 || unitPrice < 0 || conversionQty < 1) {
            throw new IllegalArgumentException("Parameter harga atau konversi tidak valid");
        }
        long normalTotal = Math.multiplyExact(baseUnitPrice, (long) conversionQty);
        long savings = normalTotal - unitPrice;
        return Math.max(0L, savings);
    }

    /**
     * Menghitung subtotal baris transaksi dengan validasi keras diskon item:
     * {@code 0 <= itemDiscount <= qty * unitPrice}.
     */
    public static long calculateLineSubtotal(int qty, long unitPrice, long itemDiscount) {
        if (qty < 1) {
            throw new IllegalArgumentException("Jumlah minimal 1");
        }
        if (unitPrice < 0) {
            throw new IllegalArgumentException("Harga satuan tidak boleh negatif");
        }
        long gross = Math.multiplyExact((long) qty, unitPrice);
        if (itemDiscount < 0 || itemDiscount > gross) {
            throw new IllegalArgumentException(
                    "Diskon item harus di antara 0 dan subtotal kotor (" + gross + ")");
        }
        return gross - itemDiscount;
    }

    /**
     * Memformat tampilan stok dasar beserta ekuivalen satuan terbesarnya.
     * Contoh: {@code 29 Botol} dengan {@code Dus (12)} => {@code "29 Botol (2 Dus 5 Botol)"}.
     */
    @NonNull
    public static String formatStockBreakdown(
            int baseStockQty,
            @NonNull String baseUnitName,
            @Nullable List<UnitSpec> units) {
        String baseLabel = baseStockQty + " " + baseUnitName;
        if (baseStockQty <= 0 || units == null || units.isEmpty()) {
            return baseLabel;
        }

        List<UnitSpec> largerUnits = new ArrayList<>();
        for (UnitSpec u : units) {
            if (u != null && u.conversionQty > 1) {
                largerUnits.add(u);
            }
        }
        if (largerUnits.isEmpty()) {
            return baseLabel;
        }

        largerUnits.sort(Comparator.comparingInt((UnitSpec u) -> u.conversionQty).reversed());
        for (UnitSpec candidate : largerUnits) {
            int fullPacks = baseStockQty / candidate.conversionQty;
            if (fullPacks <= 0) {
                continue;
            }
            int remainder = baseStockQty % candidate.conversionQty;
            if (remainder == 0) {
                return baseLabel + " (" + fullPacks + " " + candidate.unitName + ")";
            }
            return baseLabel + " (" + fullPacks + " " + candidate.unitName + " " + remainder + " " + baseUnitName + ")";
        }
        return baseLabel;
    }
}
