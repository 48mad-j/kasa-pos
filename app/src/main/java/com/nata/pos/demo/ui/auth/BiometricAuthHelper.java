package com.nata.pos.demo.ui.auth;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import java.util.concurrent.Executor;

/**
 * Pembungkus BiometricPrompt untuk autentikasi sidik jari lokal dengan fallback ke PIN 4 digit.
 */
public final class BiometricAuthHelper {
    private static final int ALLOWED_AUTHENTICATORS =
            BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.BIOMETRIC_WEAK;

    public enum Availability {
        READY,
        NOT_ENROLLED,
        UNAVAILABLE
    }

    public interface Callback {
        void onAuthenticated();
        void onFailedAttempt();
        void onFallbackOrCancelled(@Nullable String errorMessage);
    }

    private BiometricAuthHelper() {}

    @NonNull
    public static Availability checkAvailability(@NonNull Context context) {
        int result = BiometricManager.from(context).canAuthenticate(ALLOWED_AUTHENTICATORS);
        if (result == BiometricManager.BIOMETRIC_SUCCESS) {
            return Availability.READY;
        }
        if (result == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
            return Availability.NOT_ENROLLED;
        }
        return Availability.UNAVAILABLE;
    }

    @NonNull
    public static String describeAvailability(@NonNull Availability availability) {
        switch (availability) {
            case READY:
                return "Sidik jari perangkat siap digunakan untuk membuka kunci.";
            case NOT_ENROLLED:
                return "Sidik jari belum didaftarkan di Pengaturan keamanan perangkat ini.";
            case UNAVAILABLE:
            default:
                return "Perangkat ini tidak mendukung sensor sidik jari.";
        }
    }

    public static void authenticate(
            @NonNull Fragment fragment,
            @NonNull String title,
            @NonNull String subtitle,
            @NonNull Callback callback) {
        if (!fragment.isAdded()) return;
        Executor executor = ContextCompat.getMainExecutor(fragment.requireContext());
        BiometricPrompt prompt = new BiometricPrompt(fragment, executor, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                callback.onAuthenticated();
            }

            @Override
            public void onAuthenticationFailed() {
                callback.onFailedAttempt();
            }

            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                // Pembatalan normal atau pilih "Gunakan PIN" tidak ditampilkan sebagai pesan error.
                if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                        || errorCode == BiometricPrompt.ERROR_USER_CANCELED
                        || errorCode == BiometricPrompt.ERROR_CANCELED) {
                    callback.onFallbackOrCancelled(null);
                } else {
                    callback.onFallbackOrCancelled(errString.toString());
                }
            }
        });

        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
                .setNegativeButtonText("Gunakan PIN")
                .build();

        prompt.authenticate(promptInfo);
    }
}
