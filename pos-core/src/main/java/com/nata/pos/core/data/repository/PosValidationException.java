package com.nata.pos.core.data.repository;

import androidx.annotation.NonNull;

/** Pengecualian validasi aturan bisnis POS (stok kurang, diskon invalid, alasan void, dll). */
public class PosValidationException extends RuntimeException {
    public PosValidationException(@NonNull String message) {
        super(message);
    }
}
