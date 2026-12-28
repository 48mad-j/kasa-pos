package com.nata.pos.core.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Penyedia waktu UTC ISO-8601 yang dapat di-inject agar unit test deterministik
 * (mis. uji lockout PIN 30 detik & uji debounce 2 detik tanpa Thread.sleep).
 * Format tetap 3 digit milidetik ({@code yyyy-MM-dd'T'HH:mm:ss.SSS'Z'}) menjamin
 * perbandingan leksikografis TEXT SQLite selalu konsisten pada batas detik/tengah malam.
 */
public interface TimeProvider {
    DateTimeFormatter FIXED_UTC_ISO_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    @NonNull
    Instant nowUtc();

    @NonNull
    default String nowUtcIso8601() {
        return formatUtcIso8601(nowUtc());
    }

    @NonNull
    static String formatUtcIso8601(@NonNull Instant instant) {
        return FIXED_UTC_ISO_FORMATTER.format(instant);
    }

    @NonNull
    default ZonedDateTime nowLocal() {
        return nowUtc().atZone(ZoneId.systemDefault());
    }

    @NonNull
    static TimeProvider system() {
        return Instant::now;
    }

    @Nullable
    static Instant tryParseIso(@Nullable String iso) {
        if (iso == null || iso.trim().isEmpty()) {
            return null;
        }
        try {
            return Instant.parse(iso.trim());
        } catch (Exception ignored) {
            try {
                return ZonedDateTime.parse(iso.trim()).toInstant();
            } catch (Exception ignored2) {
                return null;
            }
        }
    }
}
