package com.nata.pos.core.util;

import androidx.annotation.NonNull;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * Utilitas hashing PIN 4 digit menggunakan salted SHA-256 ({@code salt:pin})
 * dan verifikasi constant-time (100% kompatibel dengan format hash NATA POS Flutter).
 */
public final class PinHasher {
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final char[] HEX_CHARS = "0123456789abcdef".toCharArray();

    private PinHasher() {}

    /** Menghasilkan salt acak 16-byte dalam format hex lowercase (32 karakter). */
    @NonNull
    public static String generateSalt() {
        byte[] bytes = new byte[16];
        SECURE_RANDOM.nextBytes(bytes);
        return toHex(bytes);
    }

    /** Menghitung hash SHA-256 hex lowercase dari kombinasi {@code salt:pin}. */
    @NonNull
    public static String hashPin(@NonNull String pin, @NonNull String salt) {
        if (pin == null || salt == null) {
            throw new IllegalArgumentException("PIN dan salt tidak boleh null");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] payload = (salt + ":" + pin).getBytes(StandardCharsets.UTF_8);
            return toHex(digest.digest(payload));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 tidak tersedia pada runtime ini", e);
        }
    }

    /** Memverifikasi kecocokan PIN menggunakan perbandingan constant-time. */
    public static boolean verifyPin(
            @NonNull String pin,
            @NonNull String salt,
            @NonNull String expectedHash) {
        if (pin == null || salt == null || expectedHash == null) {
            return false;
        }
        String actual = hashPin(pin, salt);
        if (actual.length() != expectedHash.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < actual.length(); i++) {
            diff |= actual.charAt(i) ^ expectedHash.charAt(i);
        }
        return diff == 0;
    }

    @NonNull
    private static String toHex(@NonNull byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = HEX_CHARS[v >>> 4];
            out[i * 2 + 1] = HEX_CHARS[v & 0x0F];
        }
        return new String(out);
    }
}
