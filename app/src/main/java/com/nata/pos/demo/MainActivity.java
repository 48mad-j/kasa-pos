package com.nata.pos.demo;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewParent;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.IdRes;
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
import com.nata.pos.demo.ui.common.OnboardingTourPrefs;
import com.nata.pos.demo.ui.common.SplashGifView;
import com.nata.pos.demo.ui.common.SpotlightTourOverlayView;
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
 * - Badge jumlah stok kritis/habis live pada tab Barang, skala teks Normal/Besar, dan Tutorial Interaktif 6 Langkah
 */
public class MainActivity extends AppCompatActivity {
    public static final String PREFS_UI = "kasa_ui_prefs";
    public static final String KEY_LARGE_TEXT = "large_text_enabled";
    public static final String KEY_THEME_MODE = "dokan_theme_mode";
    private static final float FONT_SCALE_LARGE = 1.12f;
    private static final long SPLASH_GIF_DURATION_MS = 3000L;
    private static final long SPLASH_FADE_OUT_MS = 220L;

    private static final String STATE_TOUR_ACTIVE = "state_tour_active";
    private static final String STATE_TOUR_INDEX = "state_tour_index";
    private static final String STATE_TOUR_AUTO = "state_tour_auto";
    private static final String STATE_TOUR_RETURN_TAB = "state_tour_return_tab";

    private static final class TourStep {
        @NonNull final AppTab tab;
        @NonNull final String title;
        @NonNull final String body;
        @Nullable final String emptyCartBody;
        @IdRes final int primaryTargetId;
        @IdRes final int secondaryTargetId;
        final boolean isPaymentStep;
        final boolean scrollIntoView;

        TourStep(
                @NonNull AppTab tab,
                @NonNull String title,
                @NonNull String body,
                @Nullable String emptyCartBody,
                @IdRes int primaryTargetId,
                @IdRes int secondaryTargetId,
                boolean isPaymentStep,
                boolean scrollIntoView) {
            this.tab = tab;
            this.title = title;
            this.body = body;
            this.emptyCartBody = emptyCartBody;
            this.primaryTargetId = primaryTargetId;
            this.secondaryTargetId = secondaryTargetId;
            this.isPaymentStep = isPaymentStep;
            this.scrollIntoView = scrollIntoView;
        }
    }

    private static final TourStep[] TOUR_STEPS = {
        new TourStep(
                AppTab.KASIR,
                "Cari barang cepat",
                "Ketik nama barang, kategori, atau arahkan scanner eksternal ke kolom ini untuk menemukan produk langsung.",
                null,
                R.id.boxKasirSearch,
                R.id.etKasirSearch,
                false,
                false),
        new TourStep(
                AppTab.KASIR,
                "Scan barcode kamera",
                "Ketuk ikon barcode ini untuk memindai dengan kamera HP. Jika kode belum terdaftar, form tambah barang langsung terbuka.",
                null,
                R.id.btnKasirBarcodeQuick,
                0,
                false,
                false),
        new TourStep(
                AppTab.KASIR,
                "Keranjang dan pembayaran",
                "Ketuk area ini untuk mengatur jumlah barang, lalu pilih Tunai, Transfer, QRIS, atau Kasbon dalam satu layar.",
                "Saat Anda memilih barang di katalog, bilah Bayar muncul di bagian bawah ini untuk menyelesaikan Tunai, Transfer, QRIS, atau Kasbon.",
                R.id.tabletCartPane,
                R.id.stickyCartBar,
                true,
                false),
        new TourStep(
                AppTab.BARANG,
                "Tambah barang baru",
                "Ketuk tombol plus ini untuk menambah produk satuan biasa atau curah timbang, lengkap dengan stok dan harga modal.",
                null,
                R.id.btnBarangAdd,
                0,
                false,
                false),
        new TourStep(
                AppTab.TRANSAKSI,
                "Riwayat dan buku kasbon",
                "Pindah antara Riwayat Transaksi dan Buku Kasbon di sini untuk melihat nota, cetak ulang struk, atau mencatat cicilan pelanggan.",
                null,
                R.id.panelTrxModeTabs,
                0,
                false,
                false),
        new TourStep(
                AppTab.PROFIL,
                "Pengaturan dan ulangi tutorial",
                "Kelola identitas toko, laporan laba, printer Bluetooth, dan cadangan data di tab Profil. Ketuk kartu Tutorial Interaktif ini kapan saja untuk mengulangi panduan.",
                null,
                R.id.menuOnboardingTour,
                0,
                false,
                true)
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

    private SpotlightTourOverlayView tourOverlayRoot;
    private TextView tvTourStepPill;
    private LinearLayout tourStepProgressRow;
    private TextView tvTourTitle;
    private TextView tvTourBody;
    private MaterialButton btnTourPrev;
    private MaterialButton btnTourNext;
    private final Handler tourHandler = new Handler(Looper.getMainLooper());
    private int tourIndex = 0;
    private boolean tourActive = false;
    private boolean tourAutoStarted = false;
    @Nullable private AppTab tourReturnTab = null;
    private int tourBindToken = 0;
    private int restoredTourIndex = -1;
    private boolean restoredTourAuto = false;
    @Nullable private AppTab restoredTourReturnTab = null;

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

        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_TOUR_ACTIVE, false)) {
            restoredTourIndex = Math.max(0, Math.min(TOUR_STEPS.length - 1,
                    savedInstanceState.getInt(STATE_TOUR_INDEX, 0)));
            restoredTourAuto = savedInstanceState.getBoolean(STATE_TOUR_AUTO, false);
            String savedReturn = savedInstanceState.getString(STATE_TOUR_RETURN_TAB, null);
            if (savedReturn != null) {
                try {
                    restoredTourReturnTab = AppTab.valueOf(savedReturn);
                } catch (IllegalArgumentException ignored) {
                    restoredTourReturnTab = AppTab.KASIR;
                }
            }
        }

        tourOverlayRoot = findViewById(R.id.tourOverlayRoot);
        tvTourStepPill = findViewById(R.id.tvTourStepPill);
        tourStepProgressRow = findViewById(R.id.tourStepProgressRow);
        tvTourTitle = findViewById(R.id.tvTourTitle);
        tvTourBody = findViewById(R.id.tvTourBody);
        btnTourPrev = findViewById(R.id.btnTourPrev);
        btnTourNext = findViewById(R.id.btnTourNext);
        findViewById(R.id.btnTourSkip).setOnClickListener(v -> hideOnboardingTour(true));
        btnTourPrev.setOnClickListener(v -> retreatTourStep());
        btnTourNext.setOnClickListener(v -> advanceTourStep());
        tourOverlayRoot.setInteractionListener(new SpotlightTourOverlayView.InteractionListener() {
            @Override
            public void onTargetTapped() {
                advanceTourStep();
            }

            @Override
            public void onEscapePressed() {
                hideOnboardingTour(true);
            }
        });
        tourOverlayRoot.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (tourActive && ((r - l) != (or - ol) || (b - t) != (ob - ot))) {
                bindCurrentTourTarget(false);
            }
        });
        tourBackCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                hideOnboardingTour(true);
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
            maybeAutoStartFirstTimeTour();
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
        AppTab currentTab = viewModel.getSelectedTab().getValue();
        startOnboardingTourInternal(false, 0, currentTab != null ? currentTab : AppTab.PROFIL);
    }

    private void startOnboardingTourInternal(boolean autoStarted, int startIndex, @NonNull AppTab returnTab) {
        if (viewModel.getScreenRoute().getValue() != PosAppViewModel.ScreenRoute.MAIN) {
            return;
        }
        hideSoftKeyboard();
        tourAutoStarted = autoStarted;
        tourReturnTab = returnTab;
        tourIndex = Math.max(0, Math.min(TOUR_STEPS.length - 1, startIndex));
        tourActive = true;
        tourOverlayRoot.prepareForShow();
        tourOverlayRoot.setVisibility(View.VISIBLE);
        if (tourBackCallback != null) tourBackCallback.setEnabled(true);
        KasaDiagnosticsLog.log(
                KasaDiagnosticsLog.Category.ACTION,
                autoStarted
                        ? "Memulai Tutorial Interaktif otomatis (akun baru, 6 langkah)"
                        : "Mengulangi Tutorial Interaktif dari Profil (6 langkah)",
                false);
        renderTourStep(false);
    }

    private void maybeAutoStartFirstTimeTour() {
        if (tourActive) return;
        if (viewModel.getScreenRoute().getValue() != PosAppViewModel.ScreenRoute.MAIN) return;

        if (restoredTourIndex >= 0) {
            int idx = restoredTourIndex;
            boolean wasAuto = restoredTourAuto;
            AppTab retTab = restoredTourReturnTab != null ? restoredTourReturnTab : AppTab.KASIR;
            restoredTourIndex = -1;
            restoredTourReturnTab = null;
            startOnboardingTourInternal(wasAuto, idx, retTab);
            return;
        }

        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;
        if (OnboardingTourPrefs.consumePendingIfMatches(this, store.storeId)) {
            startOnboardingTourInternal(true, 0, AppTab.KASIR);
        }
    }

    private void hideOnboardingTour(boolean restoreTab) {
        tourBindToken++;
        tourHandler.removeCallbacksAndMessages(null);
        boolean wasActive = tourActive;
        AppTab returnTo = tourReturnTab;
        tourActive = false;
        tourReturnTab = null;

        if (tourOverlayRoot != null) {
            tourOverlayRoot.clearSpotlight();
            tourOverlayRoot.setVisibility(View.GONE);
        }
        if (tourBackCallback != null) tourBackCallback.setEnabled(false);

        if (wasActive && restoreTab && returnTo != null
                && viewModel.getScreenRoute().getValue() == PosAppViewModel.ScreenRoute.MAIN) {
            if (viewModel.getSelectedTab().getValue() != returnTo) {
                viewModel.selectTab(returnTo);
            }
            renderTab(returnTo);
        }
    }

    private void renderTourStep(boolean animateTransition) {
        if (!tourActive || tourIndex < 0 || tourIndex >= TOUR_STEPS.length) return;
        TourStep step = TOUR_STEPS[tourIndex];

        tvTourStepPill.setText(getString(R.string.tour_step_counter, tourIndex + 1, TOUR_STEPS.length));
        tvTourTitle.setText(step.title);
        tvTourBody.setText(step.body);
        btnTourPrev.setVisibility(tourIndex > 0 ? View.VISIBLE : View.GONE);
        boolean isLast = tourIndex == TOUR_STEPS.length - 1;
        btnTourNext.setText(isLast
                ? (tourAutoStarted ? R.string.tour_btn_start_selling : R.string.tour_btn_done)
                : R.string.tour_btn_next);
        renderTourProgressSegments(tourIndex);

        if (viewModel.getSelectedTab().getValue() != step.tab) {
            viewModel.selectTab(step.tab);
        }
        if (renderedTab != step.tab) {
            renderTab(step.tab);
        }
        if (!getSupportFragmentManager().isStateSaved()) {
            getSupportFragmentManager().executePendingTransactions();
        }

        bindCurrentTourTarget(animateTransition);
    }

    private void renderTourProgressSegments(int activeIndex) {
        if (tourStepProgressRow == null) return;
        tourStepProgressRow.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int gapPx = (int) (4f * d);
        int activeColor = getColor(R.color.dokan_primary);
        int idleColor = getColor(R.color.dokan_border);
        for (int i = 0; i < TOUR_STEPS.length; i++) {
            View seg = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) lp.setMarginStart(gapPx);
            seg.setLayoutParams(lp);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(3f * d);
            bg.setColor(i <= activeIndex ? activeColor : idleColor);
            seg.setBackground(bg);
            tourStepProgressRow.addView(seg);
        }
    }

    private void bindCurrentTourTarget(boolean animateTransition) {
        if (!tourActive || tourIndex < 0 || tourIndex >= TOUR_STEPS.length) return;
        final TourStep step = TOUR_STEPS[tourIndex];
        final int token = ++tourBindToken;
        tourHandler.removeCallbacksAndMessages(null);
        scheduleSpotlightResolve(step, token, animateTransition, 0, false);
    }

    private void scheduleSpotlightResolve(
            @NonNull TourStep step,
            int token,
            boolean animateTransition,
            int attempt,
            boolean scrolledOnce) {
        tourOverlayRoot.post(() -> {
            if (token != tourBindToken || !tourActive || isFinishing() || isDestroyed()) return;

            Fragment currentFrag = getSupportFragmentManager().findFragmentById(R.id.fragmentContainer);
            View fragRoot = currentFrag != null ? currentFrag.getView() : null;
            if (fragRoot == null || !fragRoot.isLaidOut() || tourOverlayRoot.getWidth() <= 0) {
                if (attempt < 12) {
                    tourHandler.postDelayed(
                            () -> scheduleSpotlightResolve(step, token, animateTransition, attempt + 1, scrolledOnce),
                            32L);
                } else {
                    tourOverlayRoot.setSpotlightTarget(null, null, false);
                }
                return;
            }

            if (step.scrollIntoView && !scrolledOnce) {
                View target = findVisibleView(fragRoot, step.primaryTargetId);
                if (target != null && scrollViewIntoViewport(target)) {
                    tourHandler.postDelayed(
                            () -> scheduleSpotlightResolve(step, token, animateTransition, attempt, true),
                            32L);
                    return;
                }
            }

            String zoneHint = null;
            RectF spotRect = null;
            if (step.isPaymentStep) {
                View tabletCart = findVisibleView(fragRoot, step.primaryTargetId);
                View phoneCartBar = findVisibleView(fragRoot, step.secondaryTargetId);
                if (tabletCart != null) {
                    spotRect = rectInOverlay(tabletCart);
                    tvTourBody.setText(step.body);
                } else if (phoneCartBar != null) {
                    spotRect = rectInOverlay(phoneCartBar);
                    tvTourBody.setText(step.body);
                } else {
                    // Keranjang ponsel masih kosong pada akun baru: sorot posisi bilah Bayar di bagian bawah.
                    spotRect = computeEmptyPhonePaymentZone();
                    if (step.emptyCartBody != null) {
                        tvTourBody.setText(step.emptyCartBody);
                    }
                    zoneHint = "Area bilah Bayar (muncul saat barang dipilih)";
                }
            } else {
                View target = findVisibleView(fragRoot, step.primaryTargetId);
                if (target == null && step.secondaryTargetId != 0) {
                    target = findVisibleView(fragRoot, step.secondaryTargetId);
                }
                if (target != null) {
                    spotRect = rectInOverlay(target);
                } else if (attempt < 10) {
                    tourHandler.postDelayed(
                            () -> scheduleSpotlightResolve(step, token, animateTransition, attempt + 1, scrolledOnce),
                            32L);
                    return;
                }
            }

            tourOverlayRoot.setSpotlightTarget(spotRect, zoneHint, animateTransition);
            ViewCompat.setAccessibilityPaneTitle(tourOverlayRoot, step.title);
            btnTourNext.requestFocus();
        });
    }

    @Nullable
    private View findVisibleView(@NonNull View root, @IdRes int id) {
        if (id == 0) return null;
        View found = root.findViewById(id);
        if (found == null || found.getVisibility() != View.VISIBLE
                || found.getWidth() <= 0 || found.getHeight() <= 0) {
            return null;
        }
        return found;
    }

    private boolean scrollViewIntoViewport(@NonNull View target) {
        ViewParent parent = target.getParent();
        ScrollView scrollView = null;
        while (parent instanceof View) {
            if (parent instanceof ScrollView) {
                scrollView = (ScrollView) parent;
                break;
            }
            parent = parent.getParent();
        }
        if (scrollView == null || scrollView.getHeight() <= 0) return false;

        int topInScroll = 0;
        View cursor = target;
        while (cursor != null && cursor != scrollView) {
            topInScroll += cursor.getTop();
            ViewParent p = cursor.getParent();
            cursor = (p instanceof View) ? (View) p : null;
        }
        int bottomInScroll = topInScroll + target.getHeight();
        int curY = scrollView.getScrollY();
        int viewH = scrollView.getHeight();
        int margin = (int) (24f * getResources().getDisplayMetrics().density);
        if (topInScroll >= curY + margin && bottomInScroll <= curY + viewH - margin) {
            return false;
        }
        int desiredY = Math.max(0, bottomInScroll - viewH + margin * 2);
        scrollView.scrollTo(0, desiredY);
        return true;
    }

    @NonNull
    private RectF rectInOverlay(@NonNull View target) {
        int[] overlayLoc = new int[2];
        int[] targetLoc = new int[2];
        tourOverlayRoot.getLocationInWindow(overlayLoc);
        target.getLocationInWindow(targetLoc);
        float left = targetLoc[0] - overlayLoc[0];
        float top = targetLoc[1] - overlayLoc[1];
        return new RectF(left, top, left + target.getWidth(), top + target.getHeight());
    }

    @Nullable
    private RectF computeEmptyPhonePaymentZone() {
        if (fragmentContainer == null || fragmentContainer.getWidth() <= 0 || fragmentContainer.getHeight() <= 0) {
            return null;
        }
        RectF fragRect = rectInOverlay(fragmentContainer);
        float d = getResources().getDisplayMetrics().density;
        float horizMargin = 16f * d;
        float bottomMargin = 10f * d;
        float barHeight = 60f * d;
        float left = fragRect.left + horizMargin;
        float right = fragRect.right - horizMargin;
        float bottom = fragRect.bottom - bottomMargin;
        float top = bottom - barHeight;
        if (right <= left || top < fragRect.top) return null;
        return new RectF(left, top, right, bottom);
    }

    private void advanceTourStep() {
        if (!tourActive) return;
        if (tourIndex + 1 >= TOUR_STEPS.length) {
            // Pada replay manual, langkah terakhir sudah berada di tab Profil.
            hideOnboardingTour(tourAutoStarted);
        } else {
            tourIndex++;
            renderTourStep(true);
        }
    }

    private void retreatTourStep() {
        if (!tourActive || tourIndex <= 0) return;
        tourIndex--;
        renderTourStep(true);
    }

    private void hideSoftKeyboard() {
        View focused = getCurrentFocus();
        if (focused == null) focused = findViewById(R.id.rootContainer);
        if (focused != null) {
            focused.clearFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            }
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

            if (tourOverlayRoot != null) {
                tourOverlayRoot.setSafeAreaInsets(sys.left, sys.top, sys.right, sys.bottom);
            }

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
            hideOnboardingTour(false);
            topAppBar.setVisibility(View.GONE);
            if (topAppBarDivider != null) topAppBarDivider.setVisibility(View.GONE);
            bottomNavContainer.setVisibility(View.GONE);
            setDarkStatusBar(false);
            renderedTab = null;
            if (!(getSupportFragmentManager().findFragmentById(R.id.fragmentContainer) instanceof SetupFragment)) {
                replaceFragment(new SetupFragment(), "setup");
            }
        } else if (route == PosAppViewModel.ScreenRoute.PIN_LOGIN) {
            hideOnboardingTour(false);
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
            maybeAutoStartFirstTimeTour();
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
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_TOUR_ACTIVE, tourActive);
        outState.putInt(STATE_TOUR_INDEX, tourIndex);
        outState.putBoolean(STATE_TOUR_AUTO, tourAutoStarted);
        if (tourReturnTab != null) {
            outState.putString(STATE_TOUR_RETURN_TAB, tourReturnTab.name());
        }
    }

    @Override
    protected void onDestroy() {
        tourBindToken++;
        tourHandler.removeCallbacksAndMessages(null);
        if (tourOverlayRoot != null) {
            tourOverlayRoot.cancelAnimations();
        }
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
