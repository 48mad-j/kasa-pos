package com.nata.pos.core.util;

import androidx.annotation.NonNull;

import java.util.UUID;

/**
 * Generator Primary Key UUID v4 (dilarang memakai auto-increment integer agar
 * aman lintas perangkat & saat restore/sinkronisasi).
 */
public final class UuidGenerator {
    private UuidGenerator() {}

    @NonNull
    public static String nextUuidV4() {
        return UUID.randomUUID().toString();
    }
}
