package com.nata.pos.core.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.util.TimeProvider;

import java.time.Duration;
import java.time.Instant;

/**
 * Pengatur jeda anti-dobel-scan (FR-05 / TC-02):
 * - Barcode yang sama dalam jeda {@code < 2 detik} diabaikan.
 * - Barcode berbeda langsung diterima tanpa jeda (0 detik).
 */
public final class BarcodeDebouncer {
    private final long debounceDurationMs;
    private final TimeProvider timeProvider;

    @Nullable
    private String lastBarcode;
    @Nullable
    private Instant lastAcceptedAt;

    public BarcodeDebouncer() {
        this(PosConstants.BARCODE_SCAN_DEBOUNCE_MS, TimeProvider.system());
    }

    public BarcodeDebouncer(long debounceDurationMs, @NonNull TimeProvider timeProvider) {
        this.debounceDurationMs = debounceDurationMs;
        this.timeProvider = timeProvider;
    }

    public synchronized boolean shouldAccept(@Nullable String rawBarcode) {
        if (rawBarcode == null) return false;
        String normalized = rawBarcode.trim();
        if (normalized.isEmpty()) return false;

        Instant now = timeProvider.nowUtc();
        if (normalized.equals(lastBarcode) && lastAcceptedAt != null) {
            long elapsedMs = Duration.between(lastAcceptedAt, now).toMillis();
            // Hanya tahan duplikat jika waktu maju dalam jendela debounce (aman bila jam perangkat mundur)
            if (elapsedMs >= 0L && elapsedMs < debounceDurationMs) {
                return false;
            }
        }

        lastBarcode = normalized;
        lastAcceptedAt = now;
        return true;
    }

    public synchronized void reset() {
        lastBarcode = null;
        lastAcceptedAt = null;
    }
}
