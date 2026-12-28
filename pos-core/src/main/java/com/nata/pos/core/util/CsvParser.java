package com.nata.pos.core.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parser CSV RFC-4180 murni Java untuk fitur Import Barang Massal (#11):
 * - Otomatis menghapus UTF-8 BOM ({@code \uFEFF}) dari file CSV yang diekspor Excel.
 * - Mendukung kolom berkoma di dalam tanda kutip ({@code "Gula Pasir, 1kg"}) dan kutip ganda ({@code ""}).
 */
public final class CsvParser {
    private CsvParser() {}

    /** Menghapus karakter UTF-8 BOM di awal teks bila ada. */
    @NonNull
    public static String stripBom(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) return "";
        return raw.charAt(0) == '\uFEFF' ? raw.substring(1) : raw;
    }

    /** Memecah satu baris CSV menjadi daftar kolom dengan dukungan tanda kutip RFC-4180. */
    @NonNull
    public static List<String> parseLine(@Nullable String rawLine) {
        List<String> cols = new ArrayList<>();
        if (rawLine == null) return cols;
        String line = stripBom(rawLine);

        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        int len = line.length();
        for (int i = 0; i < len; i++) {
            char ch = line.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(ch);
                }
            } else {
                if (ch == '"' && current.toString().trim().isEmpty()) {
                    current.setLength(0);
                    inQuotes = true;
                } else if (ch == ',') {
                    cols.add(current.toString().trim());
                    current.setLength(0);
                } else {
                    current.append(ch);
                }
            }
        }
        cols.add(current.toString().trim());
        return cols;
    }

    /** Mendeteksi baris header template import barang (contoh: {@code nama,barcode,kategori,...}). */
    public static boolean isProductImportHeader(@NonNull List<String> cols) {
        if (cols.isEmpty()) return false;
        String first = cols.get(0).toLowerCase(Locale.ROOT).trim();
        return "nama".equals(first) || "nama_barang".equals(first) || "name".equals(first);
    }
}
