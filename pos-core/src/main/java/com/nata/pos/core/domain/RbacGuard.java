package com.nata.pos.core.domain;

import androidx.annotation.NonNull;

import com.nata.pos.core.constants.PosConstants;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Penjaga aturan RBAC 2 Role (Master vs Kasir) di UI, ViewModel, dan Repository:
 * - {@code MASTER}: 4 Tab (Kasir, Barang, Transaksi, Profil), akses penuh Profil,
 *   Laporan Laba/Rugi, Kelola Kasir, dan Void Transaksi.
 * - {@code KASIR}: 3 Tab (Kasir, Barang, Transaksi Read-Only), diblokir keras
 *   dari Profil, Laporan Laba/Rugi, Kelola Kasir, dan Void Transaksi.
 */
public final class RbacGuard {
    private static final List<AppTab> MASTER_TABS = Collections.unmodifiableList(
            Arrays.asList(AppTab.KASIR, AppTab.BARANG, AppTab.TRANSAKSI, AppTab.PROFIL));
    private static final List<AppTab> KASIR_TABS = Collections.unmodifiableList(
            Arrays.asList(AppTab.KASIR, AppTab.BARANG, AppTab.TRANSAKSI));

    private RbacGuard() {}

    @NonNull
    public static List<AppTab> allowedTabsForRole(@NonNull String role) {
        if (PosConstants.UserRole.MASTER.equals(role)) return MASTER_TABS;
        if (PosConstants.UserRole.KASIR.equals(role)) return KASIR_TABS;
        return Collections.emptyList();
    }

    public static boolean canAccessTab(@NonNull String role, @NonNull AppTab tab) {
        return allowedTabsForRole(role).contains(tab);
    }

    public static boolean canAccessProfile(@NonNull String role) {
        return PosConstants.UserRole.MASTER.equals(role);
    }

    public static boolean canAccessProfitLossReport(@NonNull String role) {
        return PosConstants.UserRole.MASTER.equals(role);
    }

    public static boolean canVoidTransaction(@NonNull String role) {
        return PosConstants.UserRole.MASTER.equals(role);
    }

    public static boolean canManageCashiers(@NonNull String role) {
        return PosConstants.UserRole.MASTER.equals(role);
    }

    /** Memastikan aktor ber-role {@code MASTER}; melempar {@link UnauthorizedRoleException} jika tidak. */
    public static void assertMasterAccess(@NonNull String role, @NonNull String action) {
        if (!PosConstants.UserRole.MASTER.equals(role)) {
            throw new UnauthorizedRoleException(
                    "Akses ditolak: role " + role + " tidak diizinkan untuk " + action + ".");
        }
    }
}
