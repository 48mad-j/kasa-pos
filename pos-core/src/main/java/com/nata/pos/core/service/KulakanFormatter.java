package com.nata.pos.core.service;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.util.CurrencyFormatter;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * Pemformat Daftar Pesanan Kulakan Supplier untuk WhatsApp / Android Share Intent
 * sesuai Spesifikasi Teknis Bab 5.3 NATA POS.
 */
public final class KulakanFormatter {
    private static final String[] MONTHS_FULL_ID = {
        "Januari", "Februari", "Maret", "April", "Mei", "Juni",
        "Juli", "Agustus", "September", "Oktober", "November", "Desember"
    };

    private KulakanFormatter() {}

    public static final class KulakanOrderEntry {
        @NonNull public final ProductEntity product;
        public final int orderQty;

        public KulakanOrderEntry(@NonNull ProductEntity product, int orderQty) {
            if (orderQty < 1) {
                throw new IllegalArgumentException("Jumlah kulakan minimal 1");
            }
            if (product.costPrice < 0L) {
                throw new IllegalArgumentException("Harga modal produk tidak boleh negatif");
            }
            this.product = product;
            this.orderQty = orderQty;
        }

        public long getEstimatedCapital() {
            return Math.multiplyExact((long) orderQty, product.costPrice);
        }
    }

    @NonNull
    public static String formatSupplierOrder(
            @NonNull String storeName,
            @NonNull List<KulakanOrderEntry> entries,
            @Nullable LocalDate date) {
        LocalDate now = date != null ? date : LocalDate.now();
        String formattedDate = now.getDayOfMonth() + " "
                + MONTHS_FULL_ID[now.getMonthValue() - 1] + " " + now.getYear();

        long totalCapital = 0L;
        for (KulakanOrderEntry entry : entries) {
            totalCapital = Math.addExact(totalCapital, entry.getEstimatedCapital());
        }

        StringBuilder sb = new StringBuilder();
        sb.append("*DAFTAR PESANAN KULAKAN — ")
                .append(storeName.trim().toUpperCase(Locale.ROOT))
                .append("*\n");
        sb.append("Tanggal: ").append(formattedDate).append('\n');

        for (int i = 0; i < entries.size(); i++) {
            KulakanOrderEntry entry = entries.get(i);
            sb.append(i + 1).append(". ")
                    .append(entry.product.name)
                    .append(" — ")
                    .append(entry.orderQty).append(' ').append(entry.product.baseUnit)
                    .append(" (Est. ")
                    .append(CurrencyFormatter.formatRupiah(entry.getEstimatedCapital()))
                    .append(")\n");
        }

        sb.append("Total Estimasi Modal: ")
                .append(CurrencyFormatter.formatRupiah(totalCapital))
                .append('\n');
        sb.append("Mohon konfirmasi ketersediaan stok. Terima kasih.");
        return sb.toString();
    }

    /** Membuat Android Share Intent ({@code ACTION_SEND}) siap pakai dari Activity/Fragment. */
    @NonNull
    public static Intent buildShareIntent(
            @NonNull String storeName,
            @NonNull List<KulakanOrderEntry> entries,
            @Nullable LocalDate date) {
        String text = formatSupplierOrder(storeName, entries, date);
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        sendIntent.putExtra(Intent.EXTRA_SUBJECT, "Daftar Pesanan Kulakan — " + storeName);
        sendIntent.putExtra(Intent.EXTRA_TEXT, text);
        return Intent.createChooser(sendIntent, "Kirim Daftar Kulakan");
    }
}
