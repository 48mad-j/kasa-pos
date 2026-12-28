package com.nata.pos.demo.ui.common;

import androidx.annotation.NonNull;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pencatat diagnostik in-memory ringan untuk layar Log Error & Diagnostik (#30)
 * dengan kategori: UI / Layout, Async / Sistem, dan Aksi App.
 */
public final class KasaDiagnosticsLog {
    public enum Category {
        UI("UI / Layout"),
        ASYNC("Async / Sistem"),
        ACTION("Aksi App");

        public final String label;

        Category(@NonNull String label) {
            this.label = label;
        }
    }

    public static final class Entry {
        @NonNull public final String time;
        @NonNull public final Category category;
        @NonNull public final String message;
        public final boolean isError;

        Entry(@NonNull String time, @NonNull Category category, @NonNull String message, boolean isError) {
            this.time = time;
            this.category = category;
            this.message = message;
            this.isError = isError;
        }
    }

    private static final int MAX_ENTRIES = 80;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final List<Entry> ENTRIES = new ArrayList<>();

    private KasaDiagnosticsLog() {}

    public static synchronized void log(@NonNull Category category, @NonNull String message, boolean isError) {
        String now = LocalTime.now().format(TIME_FMT);
        ENTRIES.add(0, new Entry(now, category, message, isError));
        if (ENTRIES.size() > MAX_ENTRIES) {
            ENTRIES.remove(ENTRIES.size() - 1);
        }
    }

    @NonNull
    public static synchronized List<Entry> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(ENTRIES));
    }

    public static synchronized int errorCount() {
        int count = 0;
        for (Entry e : ENTRIES) {
            if (e.isError) count++;
        }
        return count;
    }

    public static synchronized void clear() {
        ENTRIES.clear();
    }
}
