package com.nata.pos.demo.ui.common;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.demo.MainActivity;

/**
 * Menyimpan status pemicu tutorial interaktif agar otomatis berjalan hanya sekali
 * saat akun toko benar-benar pertama kali dibuat (bukan saat restore backup atau login ulang).
 */
public final class OnboardingTourPrefs {
    public static final String KEY_PENDING_TOUR_STORE_ID = "pending_interactive_tour_store_id";
    public static final String KEY_COMPLETED_TOUR_STORE_ID = "completed_interactive_tour_store_id";

    private OnboardingTourPrefs() {}

    public static void markPendingForNewStore(@NonNull Context context, @NonNull String storeId) {
        String normalized = normalizeId(storeId);
        if (normalized == null) return;
        SharedPreferences prefs = context.getSharedPreferences(MainActivity.PREFS_UI, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_PENDING_TOUR_STORE_ID, normalized)
                .remove(KEY_COMPLETED_TOUR_STORE_ID)
                .apply();
    }

    public static void clearPending(@NonNull Context context) {
        SharedPreferences prefs = context.getSharedPreferences(MainActivity.PREFS_UI, Context.MODE_PRIVATE);
        prefs.edit()
                .remove(KEY_PENDING_TOUR_STORE_ID)
                .apply();
    }

    public static boolean consumePendingIfMatches(@NonNull Context context, @Nullable String activeStoreId) {
        SharedPreferences prefs = context.getSharedPreferences(MainActivity.PREFS_UI, Context.MODE_PRIVATE);
        String pending = prefs.getString(KEY_PENDING_TOUR_STORE_ID, null);
        String completed = prefs.getString(KEY_COMPLETED_TOUR_STORE_ID, null);
        if (!shouldAutoStart(pending, completed, activeStoreId)) {
            return false;
        }
        String normalized = normalizeId(activeStoreId);
        prefs.edit()
                .remove(KEY_PENDING_TOUR_STORE_ID)
                .putString(KEY_COMPLETED_TOUR_STORE_ID, normalized)
                .apply();
        return true;
    }

    public static boolean shouldAutoStart(
            @Nullable String pendingStoreId,
            @Nullable String completedStoreId,
            @Nullable String activeStoreId) {
        String pending = normalizeId(pendingStoreId);
        String active = normalizeId(activeStoreId);
        if (pending == null || active == null) {
            return false;
        }
        if (!pending.equals(active)) {
            return false;
        }
        String completed = normalizeId(completedStoreId);
        return !active.equals(completed);
    }

    @Nullable
    private static String normalizeId(@Nullable String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
