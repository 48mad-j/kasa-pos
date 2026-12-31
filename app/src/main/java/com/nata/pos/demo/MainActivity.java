package com.nata.pos.demo;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.navigation.NavigationBarView;
import com.google.android.material.navigationrail.NavigationRailView;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.domain.AppTab;
import com.nata.pos.demo.ui.auth.PinLoginFragment;
import com.nata.pos.demo.ui.barang.BarangFragment;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;
import com.nata.pos.demo.ui.common.SplashGifView;
import com.nata.pos.demo.ui.kasir.KasirFragment;
import com.nata.pos.demo.ui.profil.ProfilFragment;
import com.nata.pos.demo.ui.setup.SetupFragment;
import com.nata.pos.demo.ui.transaksi.TransaksiFragment;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Host Activity Utama KASA POS:
 * - Mendukung navigasi bawah (< 840dp) dan rail samping (>= 840dp) via NavigationBarView
 * - Tablet (>= 600dp) selalu memakai mode terang KASA; ponsel mendukung Terang, Gelap, dan Sistem
 * - Badge jumlah stok kritis/habis live pada tab Barang, skala teks Normal/Besar, dan Panduan 10 Langkah
 */
public class MainActivity extends AppCompatActivity {
    public static final String PREFS_UI = "kasa_ui_prefs";
    public static final String KEY_LARGE_TEXT = "large_text_enabled";
    public static final String KEY_THEME_MODE = "dokan_theme_mode";
    private static final float FONT_SCALE_LARGE = 1.12f;
    private static final long SPLASH_GIF_DURATION_MS = 3000L;
    private static final long SPLASH_FADE_OUT_MS = 220L;

    private static final String[][] TOUR_STEPS = {
        {"Atur toko dalam 2 langkah", "Isi nama toko, PIN 4 digit, dan opsi sidik jari di langkah 1, lalu pertanyaan pengaman di langkah 2 jika suatu saat lupa PIN."},
        {"Kunci PIN 4 digit dan Sidik Jari", "Buka aplikasi lewat PIN 4 digit atau sidik jari HP. Jika tidak perlu layar kunci, matikan kapan saja di menu Profil > Keamanan."},
        {"Kasir 3 tampilan: Daftar, Grid, Pemindai", "Pilih tampilan Daftar, Grid foto, atau Pemindai barcode sesuai kenyamanan tanpa kehilangan isi keranjang belanja."},
        {"Multi-satuan langsung di kartu barang", "Barang eceran dan grosir (seperti Bungkus dan Dus) bisa langsung diketuk satuannya dari daftar maupun grid foto."},
        {"Pindai barcode dan tambah barang cepat", "Ketuk ikon barcode untuk memindai dengan autofokus dan zoom. Jika barcode belum terdaftar, form Tambah Barang terbuka otomatis lalu barang langsung masuk keranjang."},
        {"Bayar Tunai, Transfer, QRIS, atau Kasbon", "Ketuk bilah Bayar di bawah atau panel Keranjang di tablet untuk memilih cara bayar lalu cetak struk atau kirim ke WhatsApp."},
        {"Kelola barang, foto, dan tanggal kedaluwarsa", "Tambahkan foto produk opsional dan pilih tanggal kedaluwarsa langsung dari kalender tanpa perlu mengetik manual."},
        {"Daftar kulakan dan impor Excel/CSV", "Buka Kulakan untuk melihat barang yang stoknya menipis, atau impor banyak barang sekaligus dari file Excel (.xlsx) atau CSV."},
        {"Riwayat transaksi dan buku kasbon", "Cek nota penjualan, batalkan transaksi jika perlu, serta catat cicilan atau pelunasan kasbon lengkap dengan bukti pembayaran."},
        {"Laporan Laba dan Pengaturan Toko", "Pantau Omzet, Laba Bersih, dan Kasbon di tab Profil, lalu atur printer Bluetooth, tampilan struk, dan cadangan data offline."}
    };

    private PosAppViewModel viewModel;

    private View topAppBar;
    @Nullable private View topAppBarDivider;
    @Nullable private View splashLoadingRoot;
    @Nullable private SplashGifView splashGifView;
    private View bottomNavContainer;
    private View fragmentContainer;
    @Nullable private TextView tvTopStoreAvatar;
    private TextView tvTopStoreName;
    private TextView tvTopUserRole;
    private ImageButton btnTopResetCart;
    private MaterialButton btnTopLogout;
    private NavigationBarView bottomNavigation;

    private View tourOverlayRoot;
    private TextView tvTourStepPill;
    private TextView tvTourTitle;
    private TextView tvTourBody;
    private MaterialButton btnTourNext;
    private int tourIndex = 0;

    private PosAppViewModel.ScreenRoute renderedRoute = null;
    @Nullable private PosAppViewModel.ScreenRoute pendingRoute = null;
    private boolean splashAnimationFinished = false;
    private AppTab renderedTab = null;
    @Nullable private OnBackPressedCallback tourBackCallback;
    @Nullable private Dialog activeDialog;
    private final AtomicLong badgeRequestSeq = new AtomicLong(0L);

    @Override
    protected void attachBaseContext(Context newBase) {
        SharedPreferences prefs = newBase.getSharedPreferences(PREFS_UI, MODE_PRIVATE);
        boolean large = prefs.getBoolean(KEY_LARGE_TEXT, false);
        Configuration cfg = new Configuration(newBase.getResources().getConfiguration());
        cfg.fontScale = large ? FONT_SCALE_LARGE : 1.0f;
        super.attachBaseContext(newBase.createConfigurationContext(cfg));
    }

    public static boolean isLargeTextEnabled(@NonNull Context context) {
        return context.getSharedPreferences(PREFS_UI, MODE_PRIVATE).getBoolean(KEY_LARGE_TEXT, false);
    }

    public static boolean isTabletDevice(@NonNull Context context) {
        return context.getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    public static int getThemeMode(@NonNull Context context) {
        if (isTabletDevice(context)) {
            return AppCompatDelegate.MODE_NIGHT_NO;
        }
        return context.getSharedPreferences(PREFS_UI, MODE_PRIVATE)
                .getInt(KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    public void setThemeMode(int mode) {
        if (isTabletDevice(this)) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
            return;
        }
        if (getThemeMode(this) == mode) return;
        getSharedPreferences(PREFS_UI, MODE_PRIVATE)
                .edit()
                .putInt(KEY_THEME_MODE, mode)
                .apply();
        AppCompatDelegate.setDefaultNightMode(mode);
        KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.UI, "Mode tampilan diubah: " + mode, false);
    }

    public void setLargeTextEnabled(boolean enabled) {
        if (isLargeTextEnabled(this) == enabled) return;
        getSharedPreferences(PREFS_UI, MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LARGE_TEXT, enabled)
                .apply();
        KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.UI,
                "Ukuran teks diubah ke " + (enabled ? "Besar (1.12x)" : "Normal (1.0x)"), false);
        recreate();
    }

    public boolean isNightModeActive() {
        if (isTabletDevice(this)) {
            return false;
        }
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppCompatDelegate.setDefaultNightMode(getThemeMode(this));
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        }
        setContentView(R.layout.activity_main);

        topAppBar = findViewById(R.id.topAppBar);
        topAppBarDivider = findViewById(R.id.topAppBarDivider);
        splashLoadingRoot = findViewById(R.id.splashLoadingRoot);
        splashGifView = findViewById(R.id.ivSplashGif);
        bottomNavContainer = findViewById(R.id.bottomNavContainer);
        fragmentContainer = findViewById(R.id.fragmentContainer);
        tvTopStoreAvatar = findViewById(R.id.tvTopStoreAvatar);
        tvTopStoreName = findViewById(R.id.tvTopStoreName);
        tvTopUserRole = findViewById(R.id.tvTopUserRole);
        btnTopResetCart = findViewById(R.id.btnTopResetCart);
        bottomNavigation = findViewById(R.id.bottomNavigation);
        btnTopLogout = findViewById(R.id.btnTopLogout);

        tourOverlayRoot = findViewById(R.id.tourOverlayRoot);
        tvTourStepPill = findViewById(R.id.tvTourStepPill);
        tvTourTitle = findViewById(R.id.tvTourTitle);
        tvTourBody = findViewById(R.id.tvTourBody);
        btnTourNext = findViewById(R.id.btnTourNext);
        findViewById(R.id.btnTourSkip).setOnClickListener(v -> hideOnboardingTour());
        btnTourNext.setOnClickListener(v -> advanceTourStep());
        tourBackCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                hideOnboardingTour();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, tourBackCallback);

        applyEdgeToEdgeInsets();

        viewModel = new ViewModelProvider(this).get(PosAppViewModel.class);
        KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.UI, "MainActivity KASA POS siap", false);
        initSplashLoadingScreen();

        btnTopLogout.setOnClickListener(v -> confirmLogout());
        btnTopResetCart.setOnClickListener(v -> confirmResetCart());
        bottomNavigation.setOnItemSelectedListener(this::onNavItemSelected);

        viewModel.getScreenRoute().observe(this, this::renderRoute);
        viewModel.getCurrentStore().observe(this, store -> {
            renderHeaderMeta(store);
            refreshLowStockNavBadge();
        });
        viewModel.getCurrentUser().observe(this, user -> {
            renderHeaderMeta(viewModel.getStoreValue());
            applyNavigationVisibility(user);
        });
        viewModel.getAppLockEnabled().observe(this, enabled -> updateHeaderActionButtons());
        viewModel.getSelectedTab().observe(this, tab -> {
            if (viewModel.getScreenRoute().getValue() == PosAppViewModel.ScreenRoute.MAIN && tab != null) {
                renderTab(tab);
            }
            updateHeaderActionButtons();
        });
        viewModel.getCartState().observe(this, state -> updateHeaderActionButtons());
        viewModel.getDataVersion().observe(this, v -> refreshLowStockNavBadge());
    }

    public void startOnboardingTour() {
        tourIndex = 0;
        renderTourStep();
        tourOverlayRoot.setVisibility(View.VISIBLE);
        if (tourBackCallback != null) tourBackCallback.setEnabled(true);
        KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION, "Memulai Panduan Aplikasi (10 Langkah)", false);
    }

    private void hideOnboardingTour() {
        if (tourOverlayRoot != null) tourOverlayRoot.setVisibility(View.GONE);
        if (tourBackCallback != null) tourBackCallback.setEnabled(false);
    }

    private void renderTourStep() {
        tvTourStepPill.setText("Langkah " + (tourIndex + 1) + " dari " + TOUR_STEPS.length);
        tvTourTitle.setText(TOUR_STEPS[tourIndex][0]);
        tvTourBody.setText(TOUR_STEPS[tourIndex][1]);
        btnTourNext.setText(tourIndex == TOUR_STEPS.length - 1 ? "Selesai" : "Lanjut");
    }

    private void advanceTourStep() {
        if (tourIndex + 1 >= TOUR_STEPS.length) {
            hideOnboardingTour();
        } else {
            tourIndex++;
            renderTourStep();
        }
    }

    @SuppressWarnings("deprecation")
    public void setDarkStatusBar(boolean forceDark) {
        boolean dark = forceDark || isNightModeActive();
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(!dark);
            controller.setAppearanceLightNavigationBars(!isNightModeActive());
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            getWindow().setStatusBarColor(getColor(
                    forceDark ? R.color.dokan_scanner_bg : R.color.dokan_panel));
            getWindow().setNavigationBarColor(getColor(R.color.dokan_panel));
        }
    }

    private void applyEdgeToEdgeInsets() {
        final int topBarBaseTop = topAppBar.getPaddingTop();
        final int bottomNavBaseBottom = bottomNavContainer.getPaddingBottom();
        final int bottomNavBaseTop = bottomNavContainer.getPaddingTop();
        final boolean isRail = bottomNavigation instanceof NavigationRailView;

        // Cegah Material 3 BottomNavigationView / NavigationRailView menambah inset sistem ganda
        // karena bottomNavContainer sudah menangani padding system bar secara terpusat.
        ViewCompat.setOnApplyWindowInsetsListener(bottomNavigation, (nav, insets) -> {
            nav.setPadding(nav.getPaddingLeft(), 0, nav.getPaddingRight(), 0);
            return insets;
        });

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootContainer), (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());

            topAppBar.setPadding(
                    topAppBar.getPaddingLeft(),
                    topBarBaseTop + sys.top,
                    topAppBar.getPaddingRight(),
                    topAppBar.getPaddingBottom());

            boolean keyboardVisible = ime.bottom > sys.bottom;
            // Older Android versions resize the window before dispatching insets.
            int keyboardSpace = android.os.Build.VERSION.SDK_INT >= 30 ? ime.bottom : 0;
            if (isRail) {
                bottomNavContainer.setPadding(
                        sys.left,
                        bottomNavBaseTop,
                        bottomNavContainer.getPaddingRight(),
                        bottomNavBaseBottom + sys.bottom);
                fragmentContainer.setPadding(0, 0, sys.right, Math.max(keyboardSpace, sys.bottom));
            } else {
                bottomNavContainer.setPadding(
                        bottomNavContainer.getPaddingLeft(),
                        bottomNavBaseTop,
                        bottomNavContainer.getPaddingRight(),
                        keyboardVisible ? 0 : (bottomNavBaseBottom + sys.bottom));
                if (topAppBar.getVisibility() != View.VISIBLE) {
                    fragmentContainer.setPadding(0, 0, 0, Math.max(sys.bottom, keyboardSpace));
                } else {
                    bottomNavContainer.setVisibility(keyboardVisible ? View.GONE : View.VISIBLE);
                    fragmentContainer.setPadding(0, 0, 0, keyboardSpace);
                }
            }
            return insets;
        });
    }

    private void initSplashLoadingScreen() {
        if (splashLoadingRoot == null) {
            splashAnimationFinished = true;
            viewModel.markSplashCompleted();
            return;
        }
        if (viewModel.isSplashCompleted()) {
            splashAnimationFinished = true;
            splashLoadingRoot.setVisibility(View.GONE);
            return;
        }
        splashAnimationFinished = false;
        splashLoadingRoot.setAlpha(1f);
        splashLoadingRoot.setVisibility(View.VISIBLE);
        applyLightSplashSystemBars();
        if (splashGifView != null) {
            splashGifView.playRawGifOnce(
                    R.raw.splash_loading,
                    SPLASH_GIF_DURATION_MS,
                    viewModel::runIo,
                    this::onSplashAnimationFinished);
        } else {
            splashAnimationFinished = true;
        }
    }

    private void onSplashAnimationFinished() {
        if (isFinishing() || isDestroyed()) return;
        splashAnimationFinished = true;
        if (pendingRoute != null && pendingRoute != PosAppViewModel.ScreenRoute.LOADING) {
            renderRoute(pendingRoute);
        }
    }

    @SuppressWarnings("deprecation")
    private void applyLightSplashSystemBars() {
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(true);
            controller.setAppearanceLightNavigationBars(true);
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            int splashBg = getColor(R.color.kasa_splash_bg);
            getWindow().setStatusBarColor(splashBg);
            getWindow().setNavigationBarColor(splashBg);
        }
    }

    private void hideSplashLoadingScreen() {
        if (splashLoadingRoot == null || splashLoadingRoot.getVisibility() != View.VISIBLE) {
            return;
        }
        splashLoadingRoot.animate()
                .alpha(0f)
                .setDuration(SPLASH_FADE_OUT_MS)
                .withEndAction(() -> {
                    if (splashLoadingRoot != null) {
                        splashLoadingRoot.setVisibility(View.GONE);
                        splashLoadingRoot.setAlpha(1f);
                    }
                    if (splashGifView != null) {
                        splashGifView.stopAndRelease();
                    }
                })
                .start();
    }

    private void renderRoute(PosAppViewModel.ScreenRoute route) {
        pendingRoute = route;
        if (route == null || route == PosAppViewModel.ScreenRoute.LOADING || !splashAnimationFinished) {
            if (splashLoadingRoot != null && !viewModel.isSplashCompleted()) {
                splashLoadingRoot.setVisibility(View.VISIBLE);
            }
            return;
        }
        viewModel.markSplashCompleted();
        hideSplashLoadingScreen();
        if (route == renderedRoute) return;
        renderedRoute = route;

        if (route == PosAppViewModel.ScreenRoute.SETUP) {
            topAppBar.setVisibility(View.GONE);
            if (topAppBarDivider != null) topAppBarDivider.setVisibility(View.GONE);
            bottomNavContainer.setVisibility(View.GONE);
            setDarkStatusBar(false);
            renderedTab = null;
            if (!(getSupportFragmentManager().findFragmentById(R.id.fragmentContainer) instanceof SetupFragment)) {
                replaceFragment(new SetupFragment(), "setup");
            }
        } else if (route == PosAppViewModel.ScreenRoute.PIN_LOGIN) {
            topAppBar.setVisibility(View.GONE);
            if (topAppBarDivider != null) topAppBarDivider.setVisibility(View.GONE);
            bottomNavContainer.setVisibility(View.GONE);
            setDarkStatusBar(false);
            renderedTab = null;
            if (!(getSupportFragmentManager().findFragmentById(R.id.fragmentContainer) instanceof PinLoginFragment)) {
                replaceFragment(new PinLoginFragment(), "pin_login");
            }
        } else if (route == PosAppViewModel.ScreenRoute.MAIN) {
            topAppBar.setVisibility(View.VISIBLE);
            if (topAppBarDivider != null) topAppBarDivider.setVisibility(View.VISIBLE);
            bottomNavContainer.setVisibility(View.VISIBLE);
            setDarkStatusBar(false);
            applyNavigationVisibility(viewModel.getUserValue());
            refreshLowStockNavBadge();
            AppTab tab = viewModel.getSelectedTab().getValue();
            renderTab(tab != null ? tab : AppTab.KASIR);
        }
        ViewCompat.requestApplyInsets(findViewById(R.id.rootContainer));
    }

    private void renderHeaderMeta(StoreEntity store) {
        if (store != null) {
            tvTopStoreName.setText(store.storeName);
            if (tvTopStoreAvatar != null) {
                tvTopStoreAvatar.setText(extractInitials(store.storeName));
            }
        }
        UserEntity user = viewModel.getUserValue();
        if (user != null) {
            boolean isWide = bottomNavigation instanceof NavigationRailView;
            tvTopUserRole.setText(isWide ? user.fullName : ("Pemilik · " + user.fullName));
        }
    }

    private void refreshLowStockNavBadge() {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null || bottomNavigation == null) return;
        final long seq = badgeRequestSeq.incrementAndGet();
        final String storeId = store.storeId;
        viewModel.runIo(() -> {
            int count = viewModel.getDatabase().productDao().countLowStockProducts(storeId);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || seq != badgeRequestSeq.get()) return;
                if (count > 0) {
                    BadgeDrawable badge = bottomNavigation.getOrCreateBadge(R.id.nav_barang);
                    badge.setVisible(true);
                    badge.setNumber(count);
                    badge.setBackgroundColor(getColor(R.color.dokan_primary));
                    badge.setBadgeTextColor(getColor(R.color.dokan_on_primary));
                } else {
                    bottomNavigation.removeBadge(R.id.nav_barang);
                }
            });
        });
    }

    private void updateHeaderActionButtons() {
        boolean onKasir = viewModel.getSelectedTab().getValue() == AppTab.KASIR;
        boolean hasItems = !viewModel.getCartValue().isEmpty();
        // On tablets, the persistent cart pane already shows btnCartClear directly in its header.
        boolean showTopReset = onKasir && hasItems && !isTabletDevice(this);
        btnTopResetCart.setVisibility(showTopReset ? View.VISIBLE : View.GONE);
        if (btnTopLogout != null) {
            btnTopLogout.setVisibility(viewModel.isAppLockEnabledValue() ? View.VISIBLE : View.GONE);
        }
    }

    private void applyNavigationVisibility(UserEntity user) {
        if (user == null) return;
        MenuItem profilItem = bottomNavigation.getMenu().findItem(R.id.nav_profil);
        if (profilItem != null) {
            profilItem.setVisible(true);
        }
    }

    private boolean onNavItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        AppTab target;
        if (id == R.id.nav_kasir) target = AppTab.KASIR;
        else if (id == R.id.nav_barang) target = AppTab.BARANG;
        else if (id == R.id.nav_transaksi) target = AppTab.TRANSAKSI;
        else if (id == R.id.nav_profil) target = AppTab.PROFIL;
        else return false;

        return viewModel.selectTab(target);
    }

    private void renderTab(@NonNull AppTab tab) {
        if (renderedTab == tab) return;
        renderedTab = tab;

        int menuId;
        Fragment targetFragment;
        switch (tab) {
            case BARANG:
                menuId = R.id.nav_barang;
                targetFragment = new BarangFragment();
                break;
            case TRANSAKSI:
                menuId = R.id.nav_transaksi;
                targetFragment = new TransaksiFragment();
                break;
            case PROFIL:
                menuId = R.id.nav_profil;
                targetFragment = new ProfilFragment();
                break;
            case KASIR:
            default:
                menuId = R.id.nav_kasir;
                targetFragment = new KasirFragment();
                break;
        }

        if (bottomNavigation.getSelectedItemId() != menuId) {
            bottomNavigation.setSelectedItemId(menuId);
        }
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragmentContainer);
        if (current == null || !tab.name().equals(current.getTag())) {
            replaceFragment(targetFragment, tab.name());
        }
        updateHeaderActionButtons();
    }

    private void replaceFragment(@NonNull Fragment fragment, @NonNull String tag) {
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragmentContainer, fragment, tag)
                .commit();
    }

    private void dismissActiveDialog() {
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        activeDialog = null;
    }

    private void confirmResetCart() {
        dismissActiveDialog();
        activeDialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Kosongkan keranjang belanja?")
                .setMessage("Hapus seluruh item yang ada di keranjang saat ini?")
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Kosongkan", (d, w) -> viewModel.clearCart())
                .show();
    }

    private void confirmLogout() {
        dismissActiveDialog();
        UserEntity user = viewModel.getUserValue();
        String name = user != null ? user.fullName : "Pemilik";
        activeDialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Kunci layar aplikasi?")
                .setMessage("Kunci sesi " + name + " dan kembali ke layar PIN / Sidik Jari?")
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Kunci", (d, w) -> {
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION, "Layar dikunci: " + name, false);
                    viewModel.logoutToPinScreen();
                })
                .show();
    }

    @Override
    protected void onDestroy() {
        if (splashLoadingRoot != null) {
            splashLoadingRoot.animate().cancel();
        }
        if (splashGifView != null) {
            splashGifView.stopAndRelease();
        }
        dismissActiveDialog();
        super.onDestroy();
    }

    @NonNull
    public static String extractInitials(@NonNull String name) {
        String stripped = name.replaceAll("\\([^)]*\\)", " ")
                .replaceAll("[^a-zA-Z0-9\\s]", " ")
                .trim();
        if (stripped.isEmpty()) return "KS";
        String[] parts = stripped.split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.ROOT);
    }
}
