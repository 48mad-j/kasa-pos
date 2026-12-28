package com.nata.pos.core.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Hasil operasi mutasi keranjang beserta pesan validasi (TC-05). */
public final class CartMutationResult {
    public final boolean success;
    @Nullable
    public final String errorMessage;
    @Nullable
    public final CartItem item;

    private CartMutationResult(boolean success, @Nullable String errorMessage, @Nullable CartItem item) {
        this.success = success;
        this.errorMessage = errorMessage;
        this.item = item;
    }

    @NonNull
    public static CartMutationResult ok(@Nullable CartItem item) {
        return new CartMutationResult(true, null, item);
    }

    @NonNull
    public static CartMutationResult ok() {
        return new CartMutationResult(true, null, null);
    }

    @NonNull
    public static CartMutationResult fail(@NonNull String message) {
        return new CartMutationResult(false, message, null);
    }
}
