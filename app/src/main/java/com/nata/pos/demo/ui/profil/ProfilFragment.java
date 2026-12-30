package com.nata.pos.demo.ui.profil;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.LocalSettingEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.repository.CheckoutRepository;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.service.LocalBackupService;
import com.nata.pos.core.service.ProfitLossReportService;
import com.nata.pos.core.service.ReceiptFormatter;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.TimeProvider;
import com.nata.pos.demo.MainActivity;
import com.nata.pos.demo.PosAppViewModel;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.ReceiptPrinter;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;
import com.nata.pos.demo.ui.common.ReportPdfExporter;
import com.nata.pos.demo.ui.common.StoreMediaHelper;
import com.nata.pos.demo.ui.common.WeeklyBarChartView;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Modul 5 (#19-#31): Hub Profil Master Dashboard Dokan (3 KPI + Grid Launcher 3 Kolom + Sub-Halaman).
 * Tablet/Lebar (>= 600dp) menampilkan Master-Detail 2 panel; ponsel membuka sub-halaman penuh.
 */
public class ProfilFragment extends Fragment {
    private enum OwnerPanel {
        PROFIT_LOSS("Laporan laba/rugi akrual"),
        STORE_PIN("Akun toko & PIN Master"),
        CASHIERS("Akun kasir"),
        AUDIT_LOGS("Log aktivitas stok & harga (BR-02)"),
        RECEIPT_TEMPLATE("Template struk (58mm / 80mm)"),
        BLUETOOTH("Scanner & printer Bluetooth"),
        BACKUP_PLAN("Backup lokal JSON & paket"),
        DIAGNOSTICS("Log error & diagnostik");

        final String title;
        OwnerPanel(String title) { this.title = title; }
    }

    private PosAppViewModel viewModel;
    private final ReceiptPrinter printer = new ReceiptPrinter(this);

    private View profilMenuPane;
    private View profilDetailPane;
    private TextView tvDetailTitle;
    private FrameLayout detailHost;
    private boolean isSplitMode = false;
    private boolean isPhoneSubpageOpen = false;
    private OwnerPanel activePanel = OwnerPanel.PROFIT_LOSS;

    private TextView tvHeroMonogram;
    private ImageView ivHeroLogo;
    private TextView tvHeroStore;
    private TextView tvHeroMeta;
    @Nullable private TextView tvKpiOmzet;
    private TextView tvKpiProfitLabel;
    private TextView tvKpiProfit;
    private TextView tvKpiDebt;
    private TextView tvMenuLabaSub;
    private TextView tvMenuCashierSub;
    private TextView tvMenuReceiptSub;
    private TextView tvMenuPrinterSub;
    private TextView tvMenuDiagSub;
    @Nullable private MaterialButton btnThemeLight;
    @Nullable private MaterialButton btnThemeDark;
    @Nullable private MaterialButton btnThemeSystem;
    private MaterialButton btnTextNormal;
    private MaterialButton btnTextLarge;

    private final Map<OwnerPanel, View> menuRows = new EnumMap<>(OwnerPanel.class);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicLong hubSeq = new AtomicLong(0L);
    private final AtomicLong reportSeq = new AtomicLong(0L);
    private final AtomicLong auditSeq = new AtomicLong(0L);
    private YearMonth selectedMonth = YearMonth.now();
    private int lastObservedDataVersion = -1;
    private boolean isExportingReport = false;
    private boolean isBackingUp = false;
    private boolean isRestoringOrResetting = false;
    @Nullable private Dialog activeDialog;
    @Nullable private TextView activeMediaStatusLabel;
    @Nullable private OnBackPressedCallback phoneBackCallback;

    private final ActivityResultLauncher<String> createBackupDocLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), this::writeBackupToUri);

    private final ActivityResultLauncher<String[]> openBackupDocLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::readBackupFromUri);

    private final ActivityResultLauncher<String[]> pickMediaLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onMediaImagePicked);

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_profil, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(PosAppViewModel.class);

        UserEntity user = viewModel.getUserValue();
        if (user == null) {
            return;
        }
        if (!RbacGuard.canAccessProfile(user.role)) {
            Toast.makeText(requireContext(), "Akses ditolak: menu Profil khusus Role Master.", Toast.LENGTH_LONG).show();
            return;
        }

        profilMenuPane = view.findViewById(R.id.profilMenuPane);
        profilDetailPane = view.findViewById(R.id.profilDetailPane);
        tvDetailTitle = view.findViewById(R.id.tvProfilDetailTitle);
        detailHost = view.findViewById(R.id.containerProfilDetailHost);
        isSplitMode = "split".equals(profilDetailPane.getTag());

        tvHeroMonogram = view.findViewById(R.id.tvProfilStoreMonogram);
        ivHeroLogo = view.findViewById(R.id.ivProfilHeroLogo);
        tvHeroStore = view.findViewById(R.id.tvProfilHeroStore);
        tvHeroMeta = view.findViewById(R.id.tvProfilHeroMeta);
        tvKpiOmzet = view.findViewById(R.id.tvProfilKpiOmzet);
        tvKpiProfitLabel = view.findViewById(R.id.tvProfilKpiProfitLabel);
        tvKpiProfit = view.findViewById(R.id.tvProfilKpiProfit);
        tvKpiDebt = view.findViewById(R.id.tvProfilKpiDebt);
        tvMenuLabaSub = view.findViewById(R.id.tvMenuLabaSub);
        tvMenuCashierSub = view.findViewById(R.id.tvMenuCashierSub);
        tvMenuReceiptSub = view.findViewById(R.id.tvMenuReceiptSub);
        tvMenuPrinterSub = view.findViewById(R.id.tvMenuPrinterSub);
        tvMenuDiagSub = view.findViewById(R.id.tvMenuDiagSub);
        btnThemeLight = view.findViewById(R.id.btnThemeLight);
        btnThemeDark = view.findViewById(R.id.btnThemeDark);
        btnThemeSystem = view.findViewById(R.id.btnThemeSystem);
        btnTextNormal = view.findViewById(R.id.btnTextNormal);
        btnTextLarge = view.findViewById(R.id.btnTextLarge);

        menuRows.clear();
        menuRows.put(OwnerPanel.PROFIT_LOSS, view.findViewById(R.id.menuLaporanLaba));
        menuRows.put(OwnerPanel.STORE_PIN, view.findViewById(R.id.menuStoreAndPin));
        menuRows.put(OwnerPanel.CASHIERS, view.findViewById(R.id.menuCashiers));
        menuRows.put(OwnerPanel.AUDIT_LOGS, view.findViewById(R.id.menuAuditLog));
        menuRows.put(OwnerPanel.RECEIPT_TEMPLATE, view.findViewById(R.id.menuReceiptTemplate));
        menuRows.put(OwnerPanel.BLUETOOTH, view.findViewById(R.id.menuBluetoothPrinter));
        menuRows.put(OwnerPanel.BACKUP_PLAN, view.findViewById(R.id.menuBackupPlan));
        menuRows.put(OwnerPanel.DIAGNOSTICS, view.findViewById(R.id.menuDiagnostics));

        for (Map.Entry<OwnerPanel, View> entry : menuRows.entrySet()) {
            if (entry.getValue() != null) {
                entry.getValue().setOnClickListener(v -> openOwnerPanel(entry.getKey(), true));
            }
        }

        view.findViewById(R.id.btnProfilHeroEdit).setOnClickListener(v -> openOwnerPanel(OwnerPanel.STORE_PIN, true));
        View btnOpenProfit = view.findViewById(R.id.btnProfilOpenProfit);
        if (btnOpenProfit != null) {
            btnOpenProfit.setOnClickListener(v -> openOwnerPanel(OwnerPanel.PROFIT_LOSS, true));
        }
        view.findViewById(R.id.menuOnboardingTour).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).startOnboardingTour();
            }
        });
        View menuResetStore = view.findViewById(R.id.menuResetStore);
        if (menuResetStore != null) {
            menuResetStore.setOnClickListener(v -> showResetStoreDialog());
        }
        view.findViewById(R.id.btnProfilLogout).setOnClickListener(v -> viewModel.logoutToPinScreen());
        View btnBack = view.findViewById(R.id.btnProfilBack);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> closePhoneSubpage());
        }

        phoneBackCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                closePhoneSubpage();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), phoneBackCallback);

        if (btnThemeLight != null) {
            btnThemeLight.setOnClickListener(v -> applyThemeMode(AppCompatDelegate.MODE_NIGHT_NO));
        }
        if (btnThemeDark != null) {
            btnThemeDark.setOnClickListener(v -> applyThemeMode(AppCompatDelegate.MODE_NIGHT_YES));
        }
        if (btnThemeSystem != null) {
            btnThemeSystem.setOnClickListener(v -> applyThemeMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM));
        }
        renderThemeModeToggle();

        btnTextNormal.setOnClickListener(v -> applyTextScale(false));
        btnTextLarge.setOnClickListener(v -> applyTextScale(true));
        renderTextScaleToggle();

        Integer initVer = viewModel.getDataVersion().getValue();
        lastObservedDataVersion = initVer != null ? initVer : 0;
        viewModel.getDataVersion().observe(getViewLifecycleOwner(), v -> {
            int ver = v != null ? v : 0;
            if (ver == lastObservedDataVersion) return;
            lastObservedDataVersion = ver;
            loadHubSummary();
            // Hanya muat ulang panel baca-saja agar input form yang sedang diketik Master tidak hilang
            boolean isReadOnlyPanel = activePanel == OwnerPanel.PROFIT_LOSS
                    || activePanel == OwnerPanel.AUDIT_LOGS
                    || activePanel == OwnerPanel.DIAGNOSTICS;
            if ((isSplitMode || isPhoneSubpageOpen) && isReadOnlyPanel) {
                openOwnerPanel(activePanel, isPhoneSubpageOpen);
            }
        });
        loadHubSummary();

        // Pada tablet/lebar, panel Laporan Laba/Rugi langsung terbuka di sisi kanan
        if (isSplitMode) {
            openOwnerPanel(OwnerPanel.PROFIT_LOSS, false);
        }
    }

    private void closePhoneSubpage() {
        if (isSplitMode) return;
        isPhoneSubpageOpen = false;
        activeMediaStatusLabel = null;
        profilDetailPane.setVisibility(View.GONE);
        profilMenuPane.setVisibility(View.VISIBLE);
        if (phoneBackCallback != null) phoneBackCallback.setEnabled(false);
    }

    private void openOwnerPanel(@NonNull OwnerPanel panel, boolean openSubpageOnPhone) {
        activePanel = panel;
        activeMediaStatusLabel = null;
        tvDetailTitle.setText(panel.title);

        if (!isSplitMode && openSubpageOnPhone) {
            isPhoneSubpageOpen = true;
            profilMenuPane.setVisibility(View.GONE);
            profilDetailPane.setVisibility(View.VISIBLE);
            if (phoneBackCallback != null) phoneBackCallback.setEnabled(true);
        }

        // Highlight kartu aktif di Tablet Master-Detail
        for (Map.Entry<OwnerPanel, View> entry : menuRows.entrySet()) {
            View row = entry.getValue();
            boolean active = isSplitMode && entry.getKey() == panel;
            if (row instanceof MaterialCardView) {
                MaterialCardView card = (MaterialCardView) row;
                card.setCardBackgroundColor(requireContext().getColor(
                        active ? R.color.dokan_primary_soft : R.color.dokan_panel));
                card.setStrokeColor(requireContext().getColor(
                        active ? R.color.dokan_primary : R.color.dokan_border));
            } else if (row != null) {
                row.setBackgroundColor(active
                        ? requireContext().getColor(R.color.dokan_primary_soft)
                        : android.graphics.Color.TRANSPARENT);
            }
        }

        detailHost.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        switch (panel) {
            case PROFIT_LOSS:
                bindProfitLossView(mountInHost(inflater, R.layout.sheet_profit_loss));
                break;
            case STORE_PIN:
                bindStoreAndPinView(mountInHost(inflater, R.layout.sheet_store_pin));
                break;
            case CASHIERS:
                bindCashiersView(mountInHost(inflater, R.layout.sheet_cashiers));
                break;
            case AUDIT_LOGS:
                bindAuditLogsView(mountInHost(inflater, R.layout.sheet_audit_logs));
                break;
            case RECEIPT_TEMPLATE:
                bindReceiptTemplateView(mountInHost(inflater, R.layout.sheet_receipt_template));
                break;
            case BLUETOOTH:
                bindBluetoothPrinterView(mountInHost(inflater, R.layout.sheet_bluetooth));
                break;
            case BACKUP_PLAN:
                bindBackupAndPlanView(mountInHost(inflater, R.layout.sheet_backup_plan));
                break;
            case DIAGNOSTICS:
                bindDiagnosticsView(mountInHost(inflater, R.layout.sheet_diagnostics));
                break;
        }
    }

    @NonNull
    private View mountInHost(@NonNull LayoutInflater inflater, int layoutResId) {
        View v = inflater.inflate(layoutResId, detailHost, false);
        v.setBackgroundColor(requireContext().getColor(R.color.dokan_surface));
        detailHost.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return v;
    }

    private void applyThemeMode(int mode) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).setThemeMode(mode);
            renderThemeModeToggle();
        }
    }

    private void renderThemeModeToggle() {
        if (btnThemeLight == null || btnThemeDark == null || btnThemeSystem == null) return;
        int currentMode = MainActivity.getThemeMode(requireContext());
        styleSegmentButton(btnThemeLight, currentMode == AppCompatDelegate.MODE_NIGHT_NO);
        styleSegmentButton(btnThemeDark, currentMode == AppCompatDelegate.MODE_NIGHT_YES);
        styleSegmentButton(btnThemeSystem, currentMode != AppCompatDelegate.MODE_NIGHT_NO
                && currentMode != AppCompatDelegate.MODE_NIGHT_YES);
    }

    private void applyTextScale(boolean large) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).setLargeTextEnabled(large);
        }
    }

    private void renderTextScaleToggle() {
        boolean large = MainActivity.isLargeTextEnabled(requireContext());
        styleSegmentButton(btnTextLarge, large);
        styleSegmentButton(btnTextNormal, !large);
    }

    private void styleSegmentButton(@NonNull MaterialButton button, boolean active) {
        int activeBg = requireContext().getColor(R.color.dokan_primary);
        int activeFg = requireContext().getColor(R.color.dokan_on_primary);
        int inactiveFg = requireContext().getColor(R.color.dokan_muted_on_soft);
        button.setBackgroundTintList(ColorStateList.valueOf(active ? activeBg : android.graphics.Color.TRANSPARENT));
        button.setTextColor(active ? activeFg : inactiveFg);
    }

    private void trackDialog(@NonNull Dialog dialog) {
        if (activeDialog != null && activeDialog.isShowing()) activeDialog.dismiss();
        activeDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (activeDialog == dialog) activeDialog = null;
        });
    }

    private void loadHubSummary() {
        StoreEntity store = viewModel.getStoreValue();
        UserEntity user = viewModel.getUserValue();
        if (store == null || user == null || !isAdded()) return;

        final Context appContext = requireContext().getApplicationContext();
        final long seq = hubSeq.incrementAndGet();
        YearMonth ym = YearMonth.now();
        viewModel.runIo(() -> {
            StoreEntity freshStore = viewModel.getDatabase().storeDao().getById(store.storeId);
            List<UserEntity> allUsers = viewModel.getDatabase().userDao().getAllForStore(store.storeId);
            int cashierCount = 0;
            for (UserEntity u : allUsers) {
                if (PosConstants.UserRole.KASIR.equals(u.role)) cashierCount++;
            }
            ProfitLossReportService.MonthlyProfitLossReport rep = viewModel.getReportService()
                    .generateMonthlyReport(store.storeId, user.userId, user.role, ym.getYear(), ym.getMonthValue());
            String savedPrinter = viewModel.getDatabase().localSettingDao()
                    .getValue(PosConstants.LocalSettingKeys.SAVED_PRINTER_NAME);
            StoreEntity effectiveStore = freshStore != null ? freshStore : store;
            Bitmap logoBmp = StoreMediaHelper.loadStoredBitmap(appContext, effectiveStore.logoPath, 256);

            int finalCashiers = cashierCount;
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null || seq != hubSeq.get()) return;
                StoreEntity s = effectiveStore;
                tvHeroMonogram.setText(MainActivity.extractInitials(s.storeName));
                if (ivHeroLogo != null) {
                    if (logoBmp != null) {
                        ivHeroLogo.setImageBitmap(logoBmp);
                        ivHeroLogo.setVisibility(View.VISIBLE);
                        tvHeroMonogram.setVisibility(View.GONE);
                    } else {
                        ivHeroLogo.setVisibility(View.GONE);
                        tvHeroMonogram.setVisibility(View.VISIBLE);
                    }
                }
                tvHeroStore.setText(s.storeName);
                tvHeroMeta.setText(user.fullName + " (Master) · Plan " + s.planType + " · Offline");
                if (tvKpiOmzet != null) {
                    tvKpiOmzet.setText(CurrencyFormatter.formatRupiah(rep.grossRevenue));
                }
                if (tvKpiProfitLabel != null) {
                    tvKpiProfitLabel.setText("Laba Bersih");
                }
                if (tvKpiProfit != null) {
                    tvKpiProfit.setText(CurrencyFormatter.formatRupiah(rep.netProfit));
                }
                if (tvKpiDebt != null) {
                    tvKpiDebt.setText(CurrencyFormatter.formatRupiah(rep.uncollectedReceivables));
                }
                tvMenuLabaSub.setText(rep.periodLabel);
                tvMenuCashierSub.setText(finalCashiers + " akun");
                tvMenuReceiptSub.setText(s.paperSize + "mm · " + s.deviceCode);
                tvMenuPrinterSub.setText(savedPrinter != null && !savedPrinter.isEmpty()
                        ? savedPrinter
                        : "Belum dipilih");
                int errs = KasaDiagnosticsLog.errorCount();
                tvMenuDiagSub.setText(errs == 0 ? "0 error" : errs + " error");
                tvMenuDiagSub.setTextColor(requireContext().getColor(
                        errs == 0 ? R.color.dokan_success : R.color.dokan_danger));
            });
        });
    }

    /** Panel 1: Laporan Laba/Rugi Akrual + Piutang Terpisah + Grafik + Ekspor PDF & Excel. */
    private void bindProfitLossView(@NonNull View v) {
        StoreEntity store = viewModel.getStoreValue();
        UserEntity user = viewModel.getUserValue();
        if (store == null || user == null) return;

        TextView tvPeriod = v.findViewById(R.id.tvReportPeriod);
        TextView tvNet = v.findViewById(R.id.tvReportNetProfit);
        TextView tvStats = v.findViewById(R.id.tvReportTrxStats);
        TextView tvBreakdown = v.findViewById(R.id.tvReportBreakdown);
        TextView tvReceivables = v.findViewById(R.id.tvReportReceivables);
        WeeklyBarChartView chart = v.findViewById(R.id.chartWeeklyProfit);

        View btnExportPdf = v.findViewById(R.id.btnExportPdf);
        View btnExportExcel = v.findViewById(R.id.btnExportExcel);

        final ProfitLossReportService.MonthlyProfitLossReport[] reportHolder = new ProfitLossReportService.MonthlyProfitLossReport[1];

        Runnable reload = () -> {
            YearMonth ym = selectedMonth;
            final long seq = reportSeq.incrementAndGet();
            reportHolder[0] = null;
            btnExportPdf.setEnabled(false);
            btnExportExcel.setEnabled(false);
            viewModel.runIo(() -> {
                ProfitLossReportService.MonthlyProfitLossReport r = viewModel.getReportService()
                        .generateMonthlyReport(store.storeId, user.userId, user.role, ym.getYear(), ym.getMonthValue());
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null || seq != reportSeq.get()) return;
                    reportHolder[0] = r;
                    btnExportPdf.setEnabled(!isExportingReport);
                    btnExportExcel.setEnabled(!isExportingReport);
                    tvPeriod.setText(r.periodLabel);
                    tvNet.setText(CurrencyFormatter.formatRupiah(r.netProfit));
                    tvStats.setText(r.completedCount + " transaksi selesai · " + r.voidedCount + " Void");
                    tvReceivables.setText(CurrencyFormatter.formatRupiah(r.uncollectedReceivables)
                            + " (" + r.unpaidKasbons.size() + " pelanggan)");

                    String summary = "Omzet Kotor   : " + CurrencyFormatter.formatRupiah(r.grossRevenue) + "\n"
                            + "Total Diskon  : -" + CurrencyFormatter.formatRupiah(r.totalDiscount) + "\n"
                            + "Total HPP     : -" + CurrencyFormatter.formatRupiah(r.totalHpp) + "\n"
                            + "Laba Bersih   : " + CurrencyFormatter.formatRupiah(r.netProfit);
                    tvBreakdown.setText(summary);
                    chart.setBuckets(r.weeklyProfits);
                });
            });
        };

        v.findViewById(R.id.btnPrevMonth).setOnClickListener(b -> { selectedMonth = selectedMonth.minusMonths(1); reload.run(); });
        v.findViewById(R.id.btnNextMonth).setOnClickListener(b -> { selectedMonth = selectedMonth.plusMonths(1); reload.run(); });

        btnExportPdf.setOnClickListener(b -> {
            if (reportHolder[0] == null || isExportingReport) return;
            final ProfitLossReportService.MonthlyProfitLossReport r = reportHolder[0];
            final Context appContext = requireContext().getApplicationContext();
            isExportingReport = true;
            btnExportPdf.setEnabled(false);
            btnExportExcel.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    Uri pdfUri = ReportPdfExporter.exportProfitLossPdf(appContext, r);
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                            "Ekspor PDF laporan: " + r.periodLabel, false);
                    mainHandler.post(() -> {
                        isExportingReport = false;
                        if (!isAdded() || getView() == null) return;
                        btnExportPdf.setEnabled(reportHolder[0] != null);
                        btnExportExcel.setEnabled(reportHolder[0] != null);
                        shareFileUri("Laporan Laba/Rugi " + r.periodLabel + ".pdf", "application/pdf", pdfUri);
                    });
                } catch (Exception e) {
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ASYNC, "Ekspor PDF gagal: " + e.getMessage(), true);
                    mainHandler.post(() -> {
                        isExportingReport = false;
                        if (!isAdded() || getView() == null) return;
                        btnExportPdf.setEnabled(reportHolder[0] != null);
                        btnExportExcel.setEnabled(reportHolder[0] != null);
                        Toast.makeText(requireContext(), "Gagal membuat PDF: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });

        btnExportExcel.setOnClickListener(b -> {
            if (reportHolder[0] == null || isExportingReport) return;
            final ProfitLossReportService.MonthlyProfitLossReport r = reportHolder[0];
            final Context appContext = requireContext().getApplicationContext();
            isExportingReport = true;
            btnExportPdf.setEnabled(false);
            btnExportExcel.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    String csvContent = viewModel.getReportService().exportFullThreeSheetCsv(r);
                    Uri csvUri = ReportPdfExporter.exportThreeSheetCsvFile(appContext, r.periodLabel, csvContent);
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                            "Ekspor Excel/CSV 3-Sheet: " + r.periodLabel, false);
                    mainHandler.post(() -> {
                        isExportingReport = false;
                        if (!isAdded() || getView() == null) return;
                        btnExportPdf.setEnabled(reportHolder[0] != null);
                        btnExportExcel.setEnabled(reportHolder[0] != null);
                        shareFileUri("Laporan Excel 3-Sheet " + r.periodLabel + ".csv", "text/csv", csvUri);
                    });
                } catch (Exception e) {
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ASYNC, "Ekspor Excel gagal: " + e.getMessage(), true);
                    mainHandler.post(() -> {
                        isExportingReport = false;
                        if (!isAdded() || getView() == null) return;
                        btnExportPdf.setEnabled(reportHolder[0] != null);
                        btnExportExcel.setEnabled(reportHolder[0] != null);
                        Toast.makeText(requireContext(), "Gagal membuat berkas Excel/CSV: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });

        reload.run();
    }

    /** Panel 2: Akun Toko & Ubah PIN Master 4 Digit (+ Upload Logo & QRIS). */
    private void bindStoreAndPinView(@NonNull View v) {
        StoreEntity store = viewModel.getStoreValue();
        UserEntity master = viewModel.getUserValue();
        if (store == null || master == null) return;

        TextInputEditText etName = v.findViewById(R.id.etStoreName);
        TextInputEditText etAddress = v.findViewById(R.id.etStoreAddress);
        TextInputEditText etPhone = v.findViewById(R.id.etStorePhone);
        TextInputEditText etMinStock = v.findViewById(R.id.etStoreMinStock);
        TextInputEditText etDeviceCode = v.findViewById(R.id.etStoreDeviceCode);
        TextView tvMediaStatus = v.findViewById(R.id.tvStoreMediaStatus);
        TextInputEditText etOldPin = v.findViewById(R.id.etOldMasterPin);
        TextInputEditText etNewPin = v.findViewById(R.id.etNewMasterPin);

        etName.setText(store.storeName);
        etAddress.setText(store.address);
        etPhone.setText(store.phone);
        etMinStock.setText(String.valueOf(store.minStockDefault));
        etDeviceCode.setText(store.deviceCode);
        activeMediaStatusLabel = tvMediaStatus;
        tvMediaStatus.setText("Logo: " + (store.logoPath != null ? "Tersimpan" : "Belum")
                + " · QRIS Statis: " + (store.qrisImagePath != null ? "Tersimpan" : "Belum"));

        v.findViewById(R.id.btnPickLogo).setOnClickListener(b -> {
            viewModel.setPendingMediaTarget("logo");
            try {
                pickMediaLauncher.launch(new String[]{"image/*"});
            } catch (ActivityNotFoundException e) {
                Toast.makeText(requireContext(), "Perangkat tidak memiliki aplikasi pemilih gambar.", Toast.LENGTH_SHORT).show();
            }
        });
        v.findViewById(R.id.btnPickQris).setOnClickListener(b -> {
            viewModel.setPendingMediaTarget("qris");
            try {
                pickMediaLauncher.launch(new String[]{"image/*"});
            } catch (ActivityNotFoundException e) {
                Toast.makeText(requireContext(), "Perangkat tidak memiliki aplikasi pemilih gambar.", Toast.LENGTH_SHORT).show();
            }
        });

        View btnSaveProfile = v.findViewById(R.id.btnSaveStoreProfile);
        final boolean[] savingProfile = {false};
        btnSaveProfile.setOnClickListener(b -> {
            if (savingProfile[0]) return;
            String newName = readText(etName);
            Long parsedMin = CurrencyFormatter.parseRupiah(readText(etMinStock));
            int minDef = parsedMin != null && parsedMin >= 0 ? parsedMin.intValue() : PosConstants.DEFAULT_MIN_STOCK;
            String dev = readText(etDeviceCode);

            savingProfile[0] = true;
            btnSaveProfile.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    StoreEntity updated = viewModel.getAuthRepo().updateStoreProfile(
                            master.userId, master.role, store.storeId,
                            newName, readText(etAddress), readText(etPhone), minDef, dev);
                    viewModel.updateStoreInMemory(updated);
                    mainHandler.post(() -> {
                        savingProfile[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnSaveProfile.setEnabled(true);
                        Toast.makeText(requireContext(), "Identitas toko diperbarui.", Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        savingProfile[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnSaveProfile.setEnabled(true);
                        Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });

        View btnChangePin = v.findViewById(R.id.btnChangeMasterPin);
        final boolean[] changingPin = {false};
        btnChangePin.setOnClickListener(b -> {
            if (changingPin[0]) return;
            String oldPin = readText(etOldPin);
            String newPin = readText(etNewPin);
            changingPin[0] = true;
            btnChangePin.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    UserEntity updatedMaster = viewModel.getAuthRepo()
                            .changeMasterPin(master.userId, oldPin, newPin);
                    viewModel.updateUserInMemory(updatedMaster);
                    mainHandler.post(() -> {
                        changingPin[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnChangePin.setEnabled(true);
                        etOldPin.setText("");
                        etNewPin.setText("");
                        Toast.makeText(requireContext(), "PIN Master berhasil diperbarui!", Toast.LENGTH_LONG).show();
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        changingPin[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnChangePin.setEnabled(true);
                        Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });
    }

    private void onMediaImagePicked(@Nullable Uri uri) {
        String target = viewModel.consumePendingMediaTarget();
        if (uri == null || target == null || !isAdded()) return;
        StoreEntity store = viewModel.getStoreValue();
        UserEntity actor = viewModel.getUserValue();
        if (store == null || actor == null) return;
        final Context appContext = requireContext().getApplicationContext();
        viewModel.runIo(() -> {
            try {
                String localPath = StoreMediaHelper.persistImageFromUri(appContext, uri, target);
                StoreEntity updated = viewModel.getAuthRepo().updateStoreMediaPath(
                        actor.userId, actor.role, store.storeId,
                        "logo".equals(target) ? localPath : null,
                        "qris".equals(target) ? localPath : null);
                viewModel.updateStoreInMemory(updated);
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null) return;
                    if (activeMediaStatusLabel != null) {
                        activeMediaStatusLabel.setText("Logo: " + (updated.logoPath != null ? "Tersimpan" : "Belum")
                                + " · QRIS Statis: " + (updated.qrisImagePath != null ? "Tersimpan" : "Belum"));
                    }
                    Toast.makeText(requireContext(),
                            ("logo".equals(target) ? "Logo toko" : "Gambar QRIS Statis") + " tersimpan secara lokal.",
                            Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(), "Gagal menyimpan gambar: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /** Panel 3: Kelola Akun Kasir. */
    private void bindCashiersView(@NonNull View v) {
        StoreEntity store = viewModel.getStoreValue();
        UserEntity actor = viewModel.getUserValue();
        if (store == null || actor == null) return;

        LinearLayout container = v.findViewById(R.id.containerSheetCashiers);
        Runnable[] reload = new Runnable[1];
        reload[0] = () -> viewModel.runIo(() -> {
            List<UserEntity> allUsers = viewModel.getDatabase().userDao().getAllForStore(store.storeId);
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null) return;
                container.removeAllViews();
                float d = getResources().getDisplayMetrics().density;
                int count = 0;
                for (UserEntity u : allUsers) {
                    if (!PosConstants.UserRole.KASIR.equals(u.role)) continue;
                    count++;

                    MaterialCardView card = new MaterialCardView(requireContext());
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    clp.bottomMargin = (int) (8 * d);
                    card.setLayoutParams(clp);
                    card.setRadius(12f * d);
                    card.setCardElevation(0f);
                    card.setCardBackgroundColor(requireContext().getColor(R.color.dokan_panel));
                    card.setStrokeWidth((int) d);
                    card.setStrokeColor(requireContext().getColor(R.color.dokan_border));

                    LinearLayout row = new LinearLayout(requireContext());
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    int p = (int) (14 * d);
                    row.setPadding(p, p, p, p);

                    LinearLayout info = new LinearLayout(requireContext());
                    info.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    infoLp.setMarginEnd((int) (8 * d));
                    info.setLayoutParams(infoLp);
                    TextView tvName = new TextView(requireContext());
                    tvName.setText(u.fullName);
                    tvName.setMaxLines(1);
                    tvName.setEllipsize(TextUtils.TruncateAt.END);
                    tvName.setTextColor(requireContext().getColor(R.color.dokan_text));
                    tvName.setTypeface(null, Typeface.BOLD);
                    tvName.setTextSize(14f);

                    TextView tvBadge = new TextView(requireContext());
                    tvBadge.setText(u.isActive ? "Aktif" : "Nonaktif");
                    tvBadge.setTextSize(11f);
                    tvBadge.setTypeface(null, Typeface.BOLD);
                    tvBadge.setTextColor(requireContext().getColor(
                            u.isActive ? R.color.dokan_success : R.color.dokan_danger));
                    info.addView(tvName);
                    info.addView(tvBadge);

                    MaterialButton btnEdit = new MaterialButton(requireContext(), null,
                            com.google.android.material.R.attr.materialButtonOutlinedStyle);
                    btnEdit.setText("Edit");
                    btnEdit.setAllCaps(false);
                    btnEdit.setCornerRadius((int) (10 * d));
                    btnEdit.setTextColor(requireContext().getColor(R.color.dokan_text));
                    btnEdit.setStrokeColor(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_border)));
                    btnEdit.setMinHeight((int) (48 * d));
                    btnEdit.setOnClickListener(b -> showEditCashierDialog(store.storeId, actor, u, reload[0]));

                    row.addView(info);
                    row.addView(btnEdit);
                    card.addView(row);
                    container.addView(card);
                }
                if (count == 0) {
                    TextView empty = new TextView(requireContext());
                    empty.setText("Belum ada akun kasir. Ketuk \"+ Kasir\" untuk membuat akun baru.");
                    empty.setTextColor(requireContext().getColor(R.color.dokan_muted));
                    container.addView(empty);
                }
            });
        });

        v.findViewById(R.id.btnSheetAddCashier).setOnClickListener(b -> showAddCashierDialog(store.storeId, actor, reload[0]));
        reload[0].run();
    }

    private void showAddCashierDialog(@NonNull String storeId, @NonNull UserEntity actor, @NonNull Runnable onDone) {
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);

        EditText etName = new EditText(requireContext());
        etName.setHint("Nama Kasir (min. 2 karakter)");
        box.addView(etName);

        EditText etPin = new EditText(requireContext());
        etPin.setHint("PIN 4 Digit Angka");
        etPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(etPin);

        Dialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Tambah Akun Kasir")
                .setView(box)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, (d, w) -> viewModel.runIo(() -> {
                    try {
                        viewModel.getAuthRepo().createCashierAccount(
                                actor.userId, actor.role, storeId,
                                etName.getText().toString().trim(),
                                etPin.getText().toString().trim());
                        mainHandler.post(() -> {
                            if (!isAdded() || getView() == null) return;
                            Toast.makeText(requireContext(), "Akun kasir berhasil dibuat.", Toast.LENGTH_SHORT).show();
                            onDone.run();
                            loadHubSummary();
                        });
                    } catch (Exception e) {
                        mainHandler.post(() -> {
                            if (!isAdded() || getView() == null) return;
                            Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                        });
                    }
                }))
                .show();
        trackDialog(dialog);
    }

    private void showEditCashierDialog(
            @NonNull String storeId,
            @NonNull UserEntity actor,
            @NonNull UserEntity cashier,
            @NonNull Runnable onDone) {
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);

        EditText etName = new EditText(requireContext());
        etName.setHint("Nama Kasir");
        etName.setText(cashier.fullName);
        box.addView(etName);

        EditText etNewPin = new EditText(requireContext());
        etNewPin.setHint("PIN Baru 4 digit (kosongkan jika tetap)");
        etNewPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(etNewPin);

        SwitchMaterial swActive = new SwitchMaterial(requireContext());
        swActive.setText("Akun Kasir Aktif");
        swActive.setChecked(cashier.isActive);
        box.addView(swActive);

        Dialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Edit Akun Kasir: " + cashier.fullName)
                .setView(box)
                .setNegativeButton(R.string.action_cancel, null)
                .setNeutralButton("Hapus Permanen", (d, w) -> viewModel.runIo(() -> {
                    try {
                        viewModel.getAuthRepo().deleteCashierAccount(actor.userId, actor.role, storeId, cashier.userId);
                        mainHandler.post(() -> {
                            if (!isAdded() || getView() == null) return;
                            Toast.makeText(requireContext(), "Akun kasir dihapus.", Toast.LENGTH_SHORT).show();
                            onDone.run();
                            loadHubSummary();
                        });
                    } catch (Exception e) {
                        mainHandler.post(() -> {
                            if (!isAdded() || getView() == null) return;
                            Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                        });
                    }
                }))
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    String nextName = etName.getText().toString().trim();
                    String nextPin = etNewPin.getText().toString().trim();
                    boolean nextActive = swActive.isChecked();
                    viewModel.runIo(() -> {
                        try {
                            viewModel.getAuthRepo().updateCashierAccount(
                                    actor.userId, actor.role, storeId,
                                    cashier.userId, nextName, nextActive, nextPin);
                            mainHandler.post(() -> {
                                if (!isAdded() || getView() == null) return;
                                Toast.makeText(requireContext(), "Data kasir diperbarui.", Toast.LENGTH_SHORT).show();
                                onDone.run();
                                loadHubSummary();
                            });
                        } catch (Exception e) {
                            mainHandler.post(() -> {
                                if (!isAdded() || getView() == null) return;
                                Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                            });
                        }
                    });
                })
                .show();
        trackDialog(dialog);
    }

    /** Panel 4: Timeline Log Aktivitas Stok & Harga (BR-02). */
    private void bindAuditLogsView(@NonNull View v) {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;

        ChipGroup chipGroup = v.findViewById(R.id.chipGroupAuditFilter);
        LinearLayout timeline = v.findViewById(R.id.containerAuditTimeline);

        Runnable loadLogs = () -> {
            int checked = chipGroup.getCheckedChipId();
            String filterAction = null;
            if (checked == R.id.chipAuditSale) filterAction = PosConstants.StockActionType.SALE;
            else if (checked == R.id.chipAuditRestock) filterAction = PosConstants.StockActionType.RESTOCK;
            else if (checked == R.id.chipAuditPrice) filterAction = PosConstants.StockActionType.PRICE_UPDATE;
            else if (checked == R.id.chipAuditRetur) filterAction = PosConstants.StockActionType.RETUR;
            else if (checked == R.id.chipAuditVoid) filterAction = PosConstants.StockActionType.VOID_RESTORE;

            final String action = filterAction;
            final long aSeq = auditSeq.incrementAndGet();
            viewModel.runIo(() -> {
                List<StockPriceLogEntity> logs = action == null
                        ? viewModel.getDatabase().stockLogDao().getRecentForStore(store.storeId, 60)
                        : viewModel.getDatabase().stockLogDao().getRecentByAction(store.storeId, action, 60);
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null || aSeq != auditSeq.get()) return;
                    timeline.removeAllViews();
                    float d = getResources().getDisplayMetrics().density;
                    if (logs.isEmpty()) {
                        TextView empty = new TextView(requireContext());
                        empty.setText("Belum ada log aktivitas pada filter ini.");
                        empty.setTextColor(requireContext().getColor(R.color.dokan_muted));
                        timeline.addView(empty);
                        return;
                    }
                    for (StockPriceLogEntity l : logs) {
                        TextView card = new TextView(requireContext());
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        lp.bottomMargin = (int) (8 * d);
                        card.setLayoutParams(lp);
                        card.setBackgroundResource(R.drawable.bg_dokan_card);
                        int p = (int) (12 * d);
                        card.setPadding(p, p, p, p);
                        card.setTextColor(requireContext().getColor(R.color.dokan_text));
                        card.setTextSize(12f);
                        String deltaStr = l.stockDelta != 0
                                ? (" · Delta " + (l.stockDelta > 0 ? "+" : "") + l.stockDelta)
                                : "";
                        card.setText("[" + l.actionType + "] "
                                + ReceiptFormatter.formatReceiptTimestamp(l.createdAt)
                                + " · " + l.actorRole + deltaStr + "\n" + l.note);
                        timeline.addView(card);
                    }
                });
            });
        };

        chipGroup.setOnCheckedStateChangeListener((g, ids) -> loadLogs.run());
        loadLogs.run();
    }

    /** Panel 5: Template Struk 58mm / 80mm dengan Live Preview Kertas Thermal Bergerigi. */
    private void bindReceiptTemplateView(@NonNull View v) {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;

        MaterialButton btn58 = v.findViewById(R.id.btnPaper58);
        MaterialButton btn80 = v.findViewById(R.id.btnPaper80);
        TextInputEditText etHeader = v.findViewById(R.id.etTplHeader);
        TextInputEditText etFooter = v.findViewById(R.id.etTplFooter);
        SwitchMaterial swLogo = v.findViewById(R.id.switchShowLogo);
        View paperContainer = v.findViewById(R.id.liveReceiptPaperContainer);
        ImageView ivLogo = v.findViewById(R.id.ivLivePreviewLogo);
        TextView tvLogo = v.findViewById(R.id.tvLivePreviewLogo);
        TextView tvPreview = v.findViewById(R.id.tvLiveReceiptPreview);

        final int[] paperSize = {store.paperSize == PosConstants.PAPER_SIZE_80MM
                ? PosConstants.PAPER_SIZE_80MM : PosConstants.PAPER_SIZE_58MM};
        final Bitmap[] logoBitmapHolder = new Bitmap[1];
        etHeader.setText(store.receiptHeader);
        etFooter.setText(store.receiptFooter);

        Runnable renderLivePreview = () -> {
            float d = getResources().getDisplayMetrics().density;
            boolean is80 = paperSize[0] == PosConstants.PAPER_SIZE_80MM;
            styleSegmentButton(btn80, is80);
            styleSegmentButton(btn58, !is80);

            ViewGroup.LayoutParams lp = paperContainer.getLayoutParams();
            lp.width = is80 ? ViewGroup.LayoutParams.MATCH_PARENT : (int) (255 * d);
            paperContainer.setLayoutParams(lp);
            boolean showLogo = swLogo.isChecked();
            if (ivLogo != null && logoBitmapHolder[0] != null) {
                ivLogo.setImageBitmap(logoBitmapHolder[0]);
                ivLogo.setVisibility(showLogo ? View.VISIBLE : View.GONE);
                tvLogo.setVisibility(View.GONE);
            } else {
                if (ivLogo != null) ivLogo.setVisibility(View.GONE);
                tvLogo.setVisibility(showLogo ? View.VISIBLE : View.GONE);
            }

            int width = is80 ? 48 : 32;
            String div = new String(new char[width]).replace('\0', '-');
            String hdr = readText(etHeader);
            if (hdr.isEmpty()) hdr = store.storeName.toUpperCase();
            String ftr = readText(etFooter);
            if (ftr.isEmpty()) ftr = "Terima kasih telah berbelanja!";

            StringBuilder prev = new StringBuilder();
            prev.append(hdr).append('\n').append(div).append('\n');
            prev.append("No  : ").append(CurrencyFormatter.generateInvoiceNo(store.deviceCode, Instant.now(), 1)).append('\n');
            prev.append(div).append('\n');
            prev.append(ReceiptFormatter.leftRight("Minyak Goreng 1L (1)", "Rp18.000", width)).append('\n');
            prev.append(ReceiptFormatter.leftRight("Indomie Goreng (2)", "Rp7.000", width)).append('\n');
            prev.append(div).append('\n');
            prev.append(ReceiptFormatter.leftRight("TOTAL", "Rp25.000", width)).append('\n');
            prev.append(ReceiptFormatter.leftRight("Bayar Tunai", "Rp50.000", width)).append('\n');
            prev.append(ReceiptFormatter.leftRight("Kembali", "Rp25.000", width)).append('\n');
            prev.append(div).append('\n');
            prev.append(ftr);
            tvPreview.setText(prev.toString());
        };

        renderLivePreview.run();

        final boolean[] userToggledLogo = {false};
        final Context appContext = requireContext().getApplicationContext();
        viewModel.runIo(() -> {
            String showLogo = viewModel.getDatabase().localSettingDao()
                    .getValue(PosConstants.LocalSettingKeys.RECEIPT_SHOW_LOGO);
            Bitmap bmp = StoreMediaHelper.loadStoredBitmap(appContext, store.logoPath, 256);
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null) return;
                logoBitmapHolder[0] = bmp;
                if (!userToggledLogo[0]) {
                    swLogo.setChecked("true".equalsIgnoreCase(showLogo));
                }
                renderLivePreview.run();
            });
        });

        TextWatcher liveWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { renderLivePreview.run(); }
        };
        etHeader.addTextChangedListener(liveWatcher);
        etFooter.addTextChangedListener(liveWatcher);
        swLogo.setOnCheckedChangeListener((b, c) -> {
            userToggledLogo[0] = true;
            renderLivePreview.run();
        });
        btn58.setOnClickListener(b -> { paperSize[0] = PosConstants.PAPER_SIZE_58MM; renderLivePreview.run(); });
        btn80.setOnClickListener(b -> { paperSize[0] = PosConstants.PAPER_SIZE_80MM; renderLivePreview.run(); });

        View btnSaveTemplate = v.findViewById(R.id.btnSaveReceiptTemplate);
        final boolean[] savingTemplate = {false};
        btnSaveTemplate.setOnClickListener(b -> {
            if (savingTemplate[0]) return;
            UserEntity actor = viewModel.getUserValue();
            if (actor == null) return;
            savingTemplate[0] = true;
            btnSaveTemplate.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    StoreEntity updated = viewModel.getAuthRepo().updateReceiptTemplate(
                            actor.userId, actor.role, store.storeId,
                            paperSize[0], readText(etHeader), readText(etFooter), swLogo.isChecked());
                    viewModel.updateStoreInMemory(updated);
                    mainHandler.post(() -> {
                        savingTemplate[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnSaveTemplate.setEnabled(true);
                        Toast.makeText(requireContext(), "Template struk " + paperSize[0] + "mm tersimpan!", Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        savingTemplate[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnSaveTemplate.setEnabled(true);
                        Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });
    }

    /** Panel 6: Scanner & Printer Bluetooth. */
    private void bindBluetoothPrinterView(@NonNull View v) {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;

        TextView tvName = v.findViewById(R.id.tvSavedPrinterName);
        TextView tvMac = v.findViewById(R.id.tvSavedPrinterMac);
        TextView tvBadge = v.findViewById(R.id.tvPrinterStatusBadge);
        LinearLayout containerPaired = v.findViewById(R.id.containerPairedPrinters);

        Runnable[] loadPrinterState = new Runnable[1];
        loadPrinterState[0] = () -> printer.withAccess(() -> {
            if (!v.isAttachedToWindow()) return;
            containerPaired.removeAllViews();
            tvBadge.setText("Memuat…");
            viewModel.runIo(() -> {
                List<String[]> paired = new ArrayList<>();
                String problem = null;
                try {
                    paired.addAll(ReceiptPrinter.paired(v.getContext().getApplicationContext()));
                } catch (java.io.IOException e) {
                    problem = e.getMessage();
                } catch (SecurityException denied) {
                    problem = "Izinkan akses Bluetooth di pengaturan aplikasi.";
                }
                String notice = problem != null ? problem : "Pasangkan printer melalui pengaturan Bluetooth, lalu muat ulang.";
                String savedName = viewModel.getDatabase().localSettingDao()
                        .getValue(PosConstants.LocalSettingKeys.SAVED_PRINTER_NAME);
                String savedMac = viewModel.getDatabase().localSettingDao()
                        .getValue(PosConstants.LocalSettingKeys.SAVED_PRINTER_MAC);
                mainHandler.post(() -> {
                    if (!isAdded() || !v.isAttachedToWindow()) return;
                    if (savedName != null && !savedName.isEmpty()) {
                        tvName.setText(savedName);
                        tvMac.setText("MAC: " + (savedMac != null ? savedMac : "-"));
                        tvBadge.setText("Tersimpan");
                        tvBadge.setBackgroundResource(R.drawable.bg_badge_success);
                        tvBadge.setTextColor(requireContext().getColor(R.color.dokan_success));
                    } else {
                        tvName.setText("Belum ada printer");
                        tvMac.setText("Pilih perangkat di bawah");
                        tvBadge.setText("Belum dipilih");
                        tvBadge.setBackgroundResource(R.drawable.bg_badge_warning);
                        tvBadge.setTextColor(requireContext().getColor(R.color.dokan_warning));
                    }

                    containerPaired.removeAllViews();
                    float d = getResources().getDisplayMetrics().density;
                    if (paired.isEmpty()) {
                        TextView empty = new TextView(requireContext());
                        empty.setText(notice);
                        empty.setTextColor(requireContext().getColor(R.color.dokan_muted));
                        containerPaired.addView(empty);
                    }
                    for (String[] dev : paired) {
                        MaterialCardView card = new MaterialCardView(requireContext());
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        lp.bottomMargin = (int) (8 * d);
                        card.setLayoutParams(lp);
                        card.setRadius(12f * d);
                        card.setCardElevation(0f);
                        card.setCardBackgroundColor(requireContext().getColor(R.color.dokan_panel));
                        card.setStrokeWidth((int) d);
                        card.setStrokeColor(requireContext().getColor(R.color.dokan_border));

                        LinearLayout row = new LinearLayout(requireContext());
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        int p = (int) (12 * d);
                        row.setPadding(p, p, p, p);

                        LinearLayout col = new LinearLayout(requireContext());
                        col.setOrientation(LinearLayout.VERTICAL);
                        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        colLp.setMarginEnd((int) (8 * d));
                        col.setLayoutParams(colLp);
                        TextView n = new TextView(requireContext());
                        n.setText(dev[0]);
                        n.setMaxLines(1);
                        n.setEllipsize(TextUtils.TruncateAt.END);
                        n.setTypeface(null, Typeface.BOLD);
                        n.setTextColor(requireContext().getColor(R.color.dokan_text));
                        TextView m = new TextView(requireContext());
                        m.setText("MAC: " + dev[1]);
                        m.setMaxLines(1);
                        m.setEllipsize(TextUtils.TruncateAt.END);
                        m.setTypeface(Typeface.MONOSPACE);
                        m.setTextSize(12f);
                        m.setTextColor(requireContext().getColor(R.color.dokan_muted));
                        col.addView(n);
                        col.addView(m);

                        boolean isSelected = dev[1].equals(savedMac);
                        MaterialButton btnPick = new MaterialButton(requireContext(), null,
                                com.google.android.material.R.attr.materialButtonOutlinedStyle);
                        btnPick.setText(isSelected ? "Aktif" : "Pilih");
                        btnPick.setAllCaps(false);
                        btnPick.setEnabled(!isSelected);
                        btnPick.setCornerRadius((int) (10 * d));
                        btnPick.setTextColor(requireContext().getColor(
                                isSelected ? R.color.dokan_primary : R.color.dokan_text));
                        btnPick.setStrokeColor(ColorStateList.valueOf(requireContext().getColor(
                                isSelected ? R.color.dokan_primary : R.color.dokan_border)));
                        btnPick.setMinHeight((int) (48 * d));
                        btnPick.setOnClickListener(b -> viewModel.runIo(() -> {
                            String now = TimeProvider.system().nowUtcIso8601();
                            viewModel.getDatabase().runInTransaction(() -> {
                                viewModel.getDatabase().localSettingDao().upsert(new LocalSettingEntity(
                                        PosConstants.LocalSettingKeys.SAVED_PRINTER_NAME, dev[0], now));
                                viewModel.getDatabase().localSettingDao().upsert(new LocalSettingEntity(
                                        PosConstants.LocalSettingKeys.SAVED_PRINTER_MAC, dev[1], now));
                            });
                            mainHandler.post(() -> {
                                if (!isAdded() || getView() == null) return;
                                Toast.makeText(requireContext(), "Printer " + dev[0] + " disimpan.", Toast.LENGTH_SHORT).show();
                                loadHubSummary();
                                loadPrinterState[0].run();
                            });
                        }));

                        row.addView(col);
                        row.addView(btnPick);
                        card.addView(row);
                        containerPaired.addView(card);
                    }
                });
            });
        });

        v.findViewById(R.id.btnPrinterTestPrint).setOnClickListener(b -> {
            TransactionEntity mockTrx = new TransactionEntity(
                    "test", store.storeId, "TEST-PRINT-" + store.deviceCode, "u",
                    Instant.now().toString(), 10_000L, 10_000L, 10_000L, PosConstants.PaymentMethod.TUNAI);
            TransactionItemEntity mockItem = new TransactionItemEntity(
                    "i", "test", "p", "Uji Cetak Thermal", "Pcs", 1, 1, 10_000L, 8_000L, 0L, 10_000L);
            byte[] bytes = ReceiptFormatter.buildEscPosBytes(
                    new CheckoutRepository.CheckoutReceipt(mockTrx, Collections.singletonList(mockItem), store, "Master", null),
                    null);
            printer.send(b, viewModel, bytes);
        });

        v.findViewById(R.id.btnReloadPrinters).setOnClickListener(b -> loadPrinterState[0].run());
        v.post(loadPrinterState[0]);
    }

    /** Panel 7: Backup Lokal JSON (DB v3), Paket Free/Pro, & Reset Toko. */
    private void bindBackupAndPlanView(@NonNull View v) {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;

        boolean isPro = PosConstants.PlanType.PRO.equals(store.planType);
        TextView tvFreeBadge = v.findViewById(R.id.tvBadgePlanFree);
        TextView tvProBadge = v.findViewById(R.id.tvBadgePlanPro);
        if (isPro) {
            tvFreeBadge.setText("Tersedia");
            tvFreeBadge.setBackgroundResource(R.drawable.bg_dokan_segmented);
            tvFreeBadge.setTextColor(requireContext().getColor(R.color.dokan_muted_on_soft));
            tvProBadge.setText("Aktif");
            tvProBadge.setBackgroundResource(R.drawable.bg_badge_success);
            tvProBadge.setTextColor(requireContext().getColor(R.color.dokan_success));
        } else {
            tvFreeBadge.setTextColor(requireContext().getColor(R.color.dokan_success));
        }

        v.findViewById(R.id.btnBackupExport).setOnClickListener(b -> startBackupExport());
        v.findViewById(R.id.btnBackupRestore).setOnClickListener(b -> {
            if (isRestoringOrResetting) return;
            try {
                openBackupDocLauncher.launch(new String[]{"application/json", "text/plain", "*/*"});
            } catch (ActivityNotFoundException e) {
                Toast.makeText(requireContext(), "Perangkat tidak memiliki aplikasi pemilih berkas.", Toast.LENGTH_SHORT).show();
            }
        });
        v.findViewById(R.id.btnResetStore).setOnClickListener(b -> showResetStoreDialog());
    }

    /** Panel 8: Log Error & Diagnostik. */
    private void bindDiagnosticsView(@NonNull View v) {
        TextView tvBanner = v.findViewById(R.id.tvDiagHealthBanner);
        ChipGroup chipGroup = v.findViewById(R.id.chipGroupDiagFilter);
        LinearLayout container = v.findViewById(R.id.containerDiagRows);

        int errCount = KasaDiagnosticsLog.errorCount();
        if (errCount == 0) {
            tvBanner.setText("Sistem Sehat · SQLite WAL + FTS4 Aktif · 0 Error");
            tvBanner.setBackgroundResource(R.drawable.bg_badge_success);
            tvBanner.setTextColor(requireContext().getColor(R.color.dokan_success));
        } else {
            tvBanner.setText("Perhatian: " + errCount + " error tercatat pada sesi ini");
            tvBanner.setBackgroundResource(R.drawable.bg_badge_danger);
            tvBanner.setTextColor(requireContext().getColor(R.color.dokan_danger_on_bg));
        }

        Runnable render = () -> {
            container.removeAllViews();
            int checked = chipGroup.getCheckedChipId();
            KasaDiagnosticsLog.Category filter = null;
            if (checked == R.id.chipDiagUi) filter = KasaDiagnosticsLog.Category.UI;
            else if (checked == R.id.chipDiagAsync) filter = KasaDiagnosticsLog.Category.ASYNC;
            else if (checked == R.id.chipDiagAction) filter = KasaDiagnosticsLog.Category.ACTION;

            float d = getResources().getDisplayMetrics().density;
            int shown = 0;
            for (KasaDiagnosticsLog.Entry e : KasaDiagnosticsLog.snapshot()) {
                if (filter != null && e.category != filter) continue;
                shown++;
                TextView row = new TextView(requireContext());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = (int) (6 * d);
                row.setLayoutParams(lp);
                row.setBackgroundResource(e.isError ? R.drawable.bg_badge_danger : R.drawable.bg_dokan_card);
                int p = (int) (10 * d);
                row.setPadding(p, p, p, p);
                row.setTextSize(12f);
                row.setTextColor(requireContext().getColor(
                        e.isError ? R.color.dokan_danger_on_bg : R.color.dokan_text));
                row.setText(e.time + " [" + e.category.label + "] " + e.message);
                container.addView(row);
            }
            if (shown == 0) {
                TextView empty = new TextView(requireContext());
                empty.setText("Belum ada log diagnostik pada kategori ini.");
                empty.setTextColor(requireContext().getColor(R.color.dokan_muted));
                container.addView(empty);
            }
        };

        chipGroup.setOnCheckedStateChangeListener((g, ids) -> render.run());
        render.run();
    }

    private void startBackupExport() {
        if (isBackingUp) return;
        StoreEntity store = viewModel.getStoreValue();
        UserEntity user = viewModel.getUserValue();
        if (store == null || user == null || !isAdded()) return;

        final Context appContext = requireContext().getApplicationContext();
        isBackingUp = true;
        viewModel.runIo(() -> {
            try {
                String json = viewModel.getBackupService().exportBackupJson(store.storeId, user.userId, user.role);
                viewModel.setPendingExportJson(json);
                mainHandler.post(() -> {
                    isBackingUp = false;
                    if (!isAdded() || getView() == null) return;
                    String fileName = "kasa-pos-backup-" + LocalDate.now() + ".json";
                    Dialog dialog = new MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Backup JSON Siap")
                            .setMessage("Ukuran data: " + json.length() + " karakter.\nPilih tujuan penyimpanan:")
                            .setNegativeButton(R.string.action_cancel, (d, w) -> viewModel.consumePendingExportJson())
                            .setNeutralButton("Bagikan File", (d, w) -> shareBackupJsonAsFile(appContext, fileName, json))
                            .setPositiveButton("Simpan ke File", (d, w) -> {
                                try {
                                    createBackupDocLauncher.launch(fileName);
                                } catch (ActivityNotFoundException e) {
                                    viewModel.consumePendingExportJson();
                                    Toast.makeText(requireContext(), "Perangkat tidak memiliki aplikasi penyimpan berkas.", Toast.LENGTH_SHORT).show();
                                }
                            })
                            .show();
                    trackDialog(dialog);
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    isBackingUp = false;
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void shareBackupJsonAsFile(@NonNull Context appContext, @NonNull String fileName, @NonNull String json) {
        viewModel.consumePendingExportJson();
        viewModel.runIo(() -> {
            try {
                Uri fileUri = ReportPdfExporter.exportBackupJsonFile(appContext, fileName, json);
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null) return;
                    shareFileUri(fileName, "application/json", fileUri);
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(), "Gagal membagikan berkas backup: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void writeBackupToUri(@Nullable Uri uri) {
        String content = viewModel.consumePendingExportJson();
        if (uri == null || !isAdded()) return;
        if (content == null) {
            Toast.makeText(requireContext(), "Data backup kedaluwarsa. Silakan ulangi Ekspor Backup.", Toast.LENGTH_LONG).show();
            return;
        }
        final Context appContext = requireContext().getApplicationContext();
        viewModel.runIo(() -> {
            try (OutputStream out = appContext.getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("Gagal membuka file tujuan.");
                out.write(content.getBytes(StandardCharsets.UTF_8));
                out.flush();
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(), "Backup JSON berhasil disimpan!", Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(), "Gagal menyimpan: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void readBackupFromUri(@Nullable Uri uri) {
        if (uri == null || !isAdded() || isRestoringOrResetting) return;
        final Context appContext = requireContext().getApplicationContext();
        isRestoringOrResetting = true;
        viewModel.runIo(() -> {
            try (InputStream in = appContext.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalStateException("File backup tidak dapat dibaca.");
                String rawJson = PosAppViewModel.readUtf8Bounded(in, PosAppViewModel.MAX_IMPORT_FILE_BYTES);
                LocalBackupService.BackupValidationSummary summary =
                        viewModel.getBackupService().validateBackupJson(rawJson);
                mainHandler.post(() -> {
                    isRestoringOrResetting = false;
                    if (!isAdded() || getView() == null) return;
                    promptRestoreConfirm(rawJson, summary);
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    isRestoringOrResetting = false;
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void promptRestoreConfirm(
            @NonNull String rawJson,
            @NonNull LocalBackupService.BackupValidationSummary summary) {
        UserEntity user = viewModel.getUserValue();
        if (user == null) return;

        EditText etPin = new EditText(requireContext());
        etPin.setHint("Konfirmasi PIN Master (4 digit)");
        etPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        etPin.setPadding(pad, pad, pad, pad);

        Dialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Konfirmasi Restore Backup")
                .setMessage("Toko backup: " + summary.storeName
                        + "\nProduk: " + summary.productCount
                        + " · Transaksi: " + summary.transactionCount
                        + " · Kasbon: " + summary.kasbonCount
                        + "\n\nSeluruh data lokal saat ini akan ditimpa dalam 1 transaksi ACID. Masukkan PIN Master:")
                .setView(etPin)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Restore Sekarang", (d, w) -> {
                    if (isRestoringOrResetting) return;
                    isRestoringOrResetting = true;
                    String pin = etPin.getText().toString().trim();
                    viewModel.runIo(() -> {
                        try {
                            LocalBackupService.BackupRestoreResult res = viewModel.getBackupService()
                                    .restoreBackupJson(rawJson, user.userId, user.role, pin);
                            viewModel.onLoginSuccess(res.masterUser, res.store);
                            mainHandler.post(() -> {
                                isRestoringOrResetting = false;
                                if (!isAdded() || getView() == null) return;
                                Toast.makeText(requireContext(),
                                        "Restore \"" + res.store.storeName + "\" berhasil!",
                                        Toast.LENGTH_LONG).show();
                            });
                        } catch (Exception e) {
                            mainHandler.post(() -> {
                                isRestoringOrResetting = false;
                                if (!isAdded() || getView() == null) return;
                                Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                            });
                        }
                    });
                })
                .show();
        trackDialog(dialog);
    }

    private void showResetStoreDialog() {
        UserEntity user = viewModel.getUserValue();
        if (user == null || isRestoringOrResetting) return;

        EditText etPin = new EditText(requireContext());
        etPin.setHint("Masukkan PIN Master (4 digit)");
        etPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        etPin.setPadding(pad, pad, pad, pad);

        Dialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Konfirmasi Reset Data Toko Lokal")
                .setMessage("PERINGATAN: Seluruh produk, transaksi, kasbon, dan akun akan dihapus permanen dalam 1 transaksi ACID. Masukkan PIN Master 4 digit:")
                .setView(etPin)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Reset Permanen", (d, w) -> {
                    if (isRestoringOrResetting) return;
                    isRestoringOrResetting = true;
                    String pin = etPin.getText().toString().trim();
                    viewModel.runIo(() -> {
                        try {
                            viewModel.getBackupService().resetLocalStore(user.userId, user.role, pin);
                            viewModel.onStoreResetCompleted();
                            mainHandler.post(() -> {
                                isRestoringOrResetting = false;
                                if (!isAdded() || getView() == null) return;
                                Toast.makeText(requireContext(), "Data toko telah direset.", Toast.LENGTH_LONG).show();
                            });
                        } catch (Exception e) {
                            mainHandler.post(() -> {
                                isRestoringOrResetting = false;
                                if (!isAdded() || getView() == null) return;
                                Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                            });
                        }
                    });
                })
                .show();
        trackDialog(dialog);
    }

    private void shareFileUri(@NonNull String subject, @NonNull String mimeType, @NonNull Uri fileUri) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mimeType);
            send.putExtra(Intent.EXTRA_SUBJECT, subject);
            send.putExtra(Intent.EXTRA_STREAM, fileUri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, subject));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(requireContext(), "Tidak ada aplikasi untuk membagikan berkas.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        activeDialog = null;
        activeMediaStatusLabel = null;
    }

    @NonNull
    private static String readText(@Nullable TextInputEditText et) {
        return et != null && et.getText() != null ? et.getText().toString().trim() : "";
    }
}
