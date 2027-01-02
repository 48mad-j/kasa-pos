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

    /** Memeriksa apakah nama satuan dasar merepresentasikan takaran seperempat kilogram. */
    public static boolean isBulkQuarterBaseUnit(@Nullable String baseUnitName) {
        if (baseUnitName == null) return false;
        String compact = baseUnitName.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
        return "1/4kg".equals(compact) || "¼kg".equals(compact);
    }

    /**
     * Memeriksa apakah produk merupakan barang curah berbasis 1/4 kg (memiliki satuan dasar 1/4 kg
     * dan satuan kelipatan 4 seperti Kg / 1 Kg).
     */
    public static boolean isBulkQuarterKg(
            @Nullable String baseUnitName,
            @Nullable List<UnitSpec> units) {
        if (!isBulkQuarterBaseUnit(baseUnitName) || units == null || units.isEmpty()) {
            return false;
        }
        for (UnitSpec u : units) {
            if (u != null && u.conversionQty == 4) {
                return true;
            }
        }
        return false;
    }

    /**
     * Memformat jumlah unit 1/4 kg ke label berat alami untuk pengguna Indonesia.
     * Contoh: {@code 400 -> "100 kg"}, {@code 401 -> "100,25 kg"}, {@code 402 -> "100,5 kg"},
     * {@code 2 -> "1/2 kg"}, {@code 1 -> "1/4 kg"}.
     */
    @NonNull
    public static String formatQuarterKgWeight(int quarterUnits) {
        if (quarterUnits == 0) return "0 kg";
        String sign = quarterUnits < 0 ? "-" : "";
        long abs = Math.abs((long) quarterUnits);
        long wholeKg = abs / 4L;
        int rem = (int) (abs % 4L);
        if (wholeKg == 0L) {
            if (rem == 1) return sign + "1/4 kg";
            if (rem == 2) return sign + "1/2 kg";
            return sign + "3/4 kg";
        }
        if (rem == 0) return sign + wholeKg + " kg";
        if (rem == 1) return sign + wholeKg + ",25 kg";
        if (rem == 2) return sign + wholeKg + ",5 kg";
        return sign + wholeKg + ",75 kg";
    }

    /**
     * Memformat tampilan stok dasar beserta ekuivalen satuan terbesarnya.
     * Contoh: {@code 29 Botol} dengan {@code Dus (12)} => {@code "29 Botol (2 Dus 5 Botol)"}.
     * Untuk barang curah {@code 1/4 kg}, langsung mengembalikan berat alami (mis. {@code "100 kg"}).
     */
    @NonNull
    public static String formatStockBreakdown(
            int baseStockQty,
            @NonNull String baseUnitName,
            @Nullable List<UnitSpec> units) {
        if (isBulkQuarterKg(baseUnitName, units)) {
            return formatQuarterKgWeight(baseStockQty);
        }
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
