package com.nata.pos.core.domain;

import androidx.annotation.NonNull;

/** Pengecualian pelanggaran otorisasi RBAC 2 Role (BR-01). */
public class UnauthorizedRoleException extends RuntimeException {
    public UnauthorizedRoleException(@NonNull String message) {
        super(message);
    }
}
