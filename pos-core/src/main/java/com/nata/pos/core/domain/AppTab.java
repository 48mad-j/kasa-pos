package com.nata.pos.core.domain;

import androidx.annotation.NonNull;

/** Destinasi tab utama shell navigasi adaptif POS (4 tab Master, 3 tab Kasir). */
public enum AppTab {
    KASIR("Kasir"),
    BARANG("Barang"),
    TRANSAKSI("Transaksi"),
    PROFIL("Profil");

    private final String label;

    AppTab(@NonNull String label) {
        this.label = label;
    }

    @NonNull
    public String getLabel() {
        return label;
    }
}
