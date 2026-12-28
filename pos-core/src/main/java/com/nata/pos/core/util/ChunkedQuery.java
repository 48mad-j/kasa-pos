package com.nata.pos.core.util;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Helper memecah query {@code IN (...)} menjadi potongan kecil (default 500 elemen)
 * agar aman terhadap batas {@code SQLITE_MAX_VARIABLE_NUMBER} (999 pada Android lama)
 * ketika jumlah produk, transaksi, atau kasbon mencapai ribuan baris.
 */
public final class ChunkedQuery {
    public static final int DEFAULT_CHUNK_SIZE = 500;

    private ChunkedQuery() {}

    @FunctionalInterface
    public interface ChunkFetcher<T, R> {
        @NonNull
        List<R> fetch(@NonNull List<T> chunk);
    }

    @NonNull
    public static <T, R> List<R> fetchInChunks(
            @NonNull Collection<T> ids,
            @NonNull ChunkFetcher<T, R> fetcher) {
        return fetchInChunks(ids, fetcher, DEFAULT_CHUNK_SIZE);
    }

    @NonNull
    public static <T, R> List<R> fetchInChunks(
            @NonNull Collection<T> ids,
            @NonNull ChunkFetcher<T, R> fetcher,
            int chunkSize) {
        if (chunkSize < 1) {
            throw new IllegalArgumentException("chunkSize minimal 1");
        }
        if (ids.isEmpty()) {
            return new ArrayList<>();
        }
        List<T> list = (ids instanceof List) ? (List<T>) ids : new ArrayList<>(ids);
        if (list.size() <= chunkSize) {
            return new ArrayList<>(fetcher.fetch(list));
        }
        List<R> results = new ArrayList<>();
        for (int i = 0; i < list.size(); i += chunkSize) {
            int end = i + Math.min(chunkSize, list.size() - i);
            results.addAll(fetcher.fetch(list.subList(i, end)));
        }
        return results;
    }
}
