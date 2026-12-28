package com.nata.pos.core.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;

/**
 * Helper pemformatan nominal Rupiah berbasis {@code long} (bilangan bulat 64-bit,
 * DILARANG double/float) dan generator nomor struk anti-bentrok.
 */
public final class CurrencyFormatter {
    private CurrencyFormatter() {}

    @NonNull
    public static String formatRupiah(long amount) {
        return formatRupiah(amount, true, false);
    }

    @NonNull
    public static String formatRupiah(long amount, boolean withSymbol, boolean showSign) {
        boolean isNegative = amount < 0;
        String digits = isNegative ? Long.toString(amount).substring(1) : Long.toString(amount);
        StringBuilder sb = new StringBuilder(digits.length() + 8);

        for (int i = 0; i < digits.length(); i++) {
            int remaining = digits.length() - i;
            if (i > 0 && remaining % 3 == 0) {
                sb.append('.');
            }
            sb.append(digits.charAt(i));
        }

        String sign = isNegative ? "-" : (showSign && amount > 0 ? "+" : "");
        String prefix = withSymbol ? "Rp" : "";
        return sign + prefix + sb;
    }

    /**
     * Mengonversi input teks nominal Rupiah (misal {@code "Rp 15.000"}) menjadi {@code Long}.
     * Mengembalikan {@code null} bila tidak mengandung digit yang valid.
     */
    @Nullable
    public static Long parseRupiah(@Nullable String input) {
        if (input == null) return null;
        String work = input.trim();
        if (work.isEmpty()) return null;

        boolean hasSign = false;
        boolean isNegative = false;
        if (work.startsWith("-") || work.startsWith("+")) {
            isNegative = work.charAt(0) == '-';
            hasSign = true;
            work = work.substring(1).trim();
        }
        String upper = work.toUpperCase(Locale.ROOT);
        if (upper.startsWith("RP")) {
            work = work.substring(2).trim();
        } else if (upper.startsWith("IDR")) {
            work = work.substring(3).trim();
        }
        if (work.startsWith("-") || work.startsWith("+")) {
            if (hasSign) return null;
            isNegative = work.charAt(0) == '-';
            work = work.substring(1).trim();
        }
        if (work.isEmpty()) return null;

        for (int i = 0; i < work.length(); i++) {
            char c = work.charAt(i);
            if (!Character.isDigit(c) && c != '.' && c != ',' && c != ' ') {
                return null;
            }
        }

        // Hapus pecahan sen (mis. "Rp 15.000,00" atau "15000.00" dari ekspor CSV Excel)
        int lastComma = work.lastIndexOf(',');
        int lastDot = work.lastIndexOf('.');
        if (lastComma > 0 && lastComma > lastDot) {
            String frac = work.substring(lastComma + 1).replace(" ", "");
            if (frac.length() == 1 || frac.length() == 2) {
                work = work.substring(0, lastComma);
            }
        } else if (lastDot > 0 && lastDot == work.indexOf('.') && lastComma < 0) {
            String frac = work.substring(lastDot + 1).replace(" ", "");
            if (frac.length() == 1 || frac.length() == 2) {
                work = work.substring(0, lastDot);
            }
        }

        String digitsOnly = work.replace(".", "").replace(",", "").replace(" ", "");
        if (digitsOnly.isEmpty()) return null;

        try {
            return Long.parseLong(isNegative ? ("-" + digitsOnly) : digitsOnly);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Menghasilkan nomor struk anti-bentrok lintas perangkat dalam zona UTC:
     * {@code NATA-[device_code]-[YYMMDD]-[4digit]}, contoh {@code NATA-D1-261125-0001}.
     * Mendukung sequence > 9999 secara aman (contoh {@code 10000}).
     */
    @NonNull
    public static String generateInvoiceNo(
            @NonNull String deviceCode,
            @NonNull Instant dateUtc,
            int sequence) {
        return generateInvoiceNo(deviceCode, dateUtc, ZoneOffset.UTC, sequence);
    }

    /**
     * Menghasilkan nomor struk anti-bentrok lintas perangkat sesuai {@link ZoneId} operasional toko
     * agar transaksi pukul 00:00–06:59 WIB tetap memakai tanggal lokal hari yang sama.
     */
    @NonNull
    public static String generateInvoiceNo(
            @NonNull String deviceCode,
            @NonNull Instant dateUtc,
            @NonNull ZoneId zoneId,
            int sequence) {
        if (sequence < 1) {
            throw new IllegalArgumentException("Urutan nomor struk minimal 1, diterima: " + sequence);
        }
        String cleanCode = sanitizeDeviceCode(deviceCode);
        ZonedDateTime zdt = dateUtc.atZone(zoneId);
        int yy = zdt.getYear() % 100;
        int mm = zdt.getMonthValue();
        int dd = zdt.getDayOfMonth();
        String seq = String.format(Locale.ROOT, "%04d", sequence);
        return String.format(Locale.ROOT, "NATA-%s-%02d%02d%02d-%s", cleanCode, yy, mm, dd, seq);
    }

    /** Menormalkan kode perangkat menjadi alfanumerik aman (mencegah wildcard LIKE & delimiter). */
    @NonNull
    public static String sanitizeDeviceCode(@Nullable String deviceCode) {
        if (deviceCode == null) return "D1";
        String clean = deviceCode.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return clean.isEmpty() ? "D1" : clean;
    }
}
