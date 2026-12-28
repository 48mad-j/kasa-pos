package com.nata.pos.demo.ui.transaksi;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.textfield.TextInputEditText;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.repository.TransactionRepository;
import com.nata.pos.core.domain.AppTab;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.service.KasbonReceiptFormatter;
import com.nata.pos.core.service.ReceiptFormatter;
import com.nata.pos.core.util.ChunkedQuery;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.PosAppViewModel;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Modul 4: Riwayat Transaksi & Buku Kasbon Master-Detail (Buku Kas Tinta & Kertas).
 * - Strip ringkasan shift harian + pintasan Laba/Rugi khusus Master
 * - Tablet/Lebar: split-pane Master-Detail langsung tanpa menutup daftar
 * - Konfirmasi VOID inline khusus Master (tanpa popup berantai), mode baca-saja untuk Kasir
 * - Cicilan kasbon dengan tombol nominal cepat (Rp20.000, Rp50.000, Lunasi sisa)
 */
public class TransaksiFragment extends Fragment {
    private PosAppViewModel viewModel;

    private TextView tvRolePill;
    private MaterialButton btnModeHistory;
    private MaterialButton btnModeKasbon;
    private View heroHistoryPulseCard;
    private TextView tvHistoryPulseLabel;
    private TextView tvHistoryPulseOmzet;
    private TextView tvHistoryPulseCounts;
    private View btnJumpToProfit;
    private View scrollHistoryFilter;
    private ChipGroup chipFilterGroup;
    private View heroKasbonCard;
    private TextView tvKasbonHeroAmount;
    private TextView tvKasbonBanner;
    private RecyclerView rvList;
    private View progressLoading;
    private View panelEmpty;
    private TextView tvEmpty;
    private View btnShowMonth;

    // Tablet/Wide Master-Detail host (null pada Ponsel)
    @Nullable private FrameLayout detailHost;
    @Nullable private String selectedTrxId;
    @Nullable private String selectedKasbonId;

    private TransactionAdapter trxAdapter;
    private KasbonAdapter kasbonAdapter;
    private ReturnLogAdapter returnLogAdapter;

    private boolean isKasbonMode = false;
    private boolean isReturFilter = false;
    private TransactionRepository.HistoryFilter currentFilter = TransactionRepository.HistoryFilter.TODAY;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicLong loadSeq = new AtomicLong(0L);
    private final AtomicLong detailSeq = new AtomicLong(0L);
    @Nullable private BottomSheetDialog activeSheet;
    private int lastObservedDataVersion = -1;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_transaksi, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(PosAppViewModel.class);

        tvRolePill = view.findViewById(R.id.tvTrxRolePill);
        btnModeHistory = view.findViewById(R.id.btnModeHistory);
        btnModeKasbon = view.findViewById(R.id.btnModeKasbon);
        heroHistoryPulseCard = view.findViewById(R.id.heroHistoryPulseCard);
        tvHistoryPulseLabel = view.findViewById(R.id.tvHistoryPulseLabel);
        tvHistoryPulseOmzet = view.findViewById(R.id.tvHistoryPulseOmzet);
        tvHistoryPulseCounts = view.findViewById(R.id.tvHistoryPulseCounts);
        btnJumpToProfit = view.findViewById(R.id.btnJumpToProfit);
        scrollHistoryFilter = view.findViewById(R.id.scrollHistoryFilter);
        chipFilterGroup = view.findViewById(R.id.chipGroupHistoryFilter);
        heroKasbonCard = view.findViewById(R.id.heroKasbonCard);
        tvKasbonHeroAmount = view.findViewById(R.id.tvKasbonHeroAmount);
        tvKasbonBanner = view.findViewById(R.id.tvKasbonSummaryBanner);
        rvList = view.findViewById(R.id.rvTransaksiList);
        progressLoading = view.findViewById(R.id.progressTransaksiLoading);
        panelEmpty = view.findViewById(R.id.panelTransaksiEmpty);
        tvEmpty = view.findViewById(R.id.tvTransaksiEmpty);
        btnShowMonth = view.findViewById(R.id.btnTransaksiShowMonth);
        detailHost = view.findViewById(R.id.containerTrxDetailHost);

        UserEntity user = viewModel.getUserValue();
        boolean isMaster = user != null && RbacGuard.canAccessProfile(user.role);
        if (tvRolePill != null) {
            tvRolePill.setText(isMaster ? "Master" : "Baca-saja (Kasir)");
            tvRolePill.setBackgroundResource(isMaster ? R.drawable.bg_badge_primary_soft : R.drawable.bg_badge_warning);
            tvRolePill.setTextColor(requireContext().getColor(
                    isMaster ? R.color.dokan_primary : R.color.dokan_warning));
        }
        if (btnJumpToProfit != null) {
            btnJumpToProfit.setVisibility(isMaster ? View.VISIBLE : View.GONE);
            btnJumpToProfit.setOnClickListener(v -> viewModel.selectTab(AppTab.PROFIL));
        }

        trxAdapter = new TransactionAdapter(this::openTransactionDetail);
        kasbonAdapter = new KasbonAdapter(new KasbonAdapter.Listener() {
            @Override public void onPayInstallment(@NonNull TransactionRepository.KasbonWithDetails kasbon) { openKasbonDetail(kasbon); }
            @Override public void onViewDetails(@NonNull TransactionRepository.KasbonWithDetails kasbon) { openKasbonDetail(kasbon); }
        });
        returnLogAdapter = new ReturnLogAdapter();

        rvList.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvList.setAdapter(trxAdapter);

        btnModeHistory.setOnClickListener(v -> switchMode(false));
        btnModeKasbon.setOnClickListener(v -> switchMode(true));

        if (btnShowMonth != null) {
            btnShowMonth.setOnClickListener(v -> {
                isReturFilter = false;
                currentFilter = TransactionRepository.HistoryFilter.MONTH;
                if (chipFilterGroup.getCheckedChipId() != R.id.chipHistMonth) {
                    chipFilterGroup.check(R.id.chipHistMonth);
                } else {
                    loadData();
                }
            });
        }

        chipFilterGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int id = group.getCheckedChipId();
            isReturFilter = (id == R.id.chipHistRetur);
            if (!isReturFilter) {
                if (id == R.id.chipHist7Days) currentFilter = TransactionRepository.HistoryFilter.SEVEN_DAYS;
                else if (id == R.id.chipHistMonth) currentFilter = TransactionRepository.HistoryFilter.MONTH;
                else if (id == R.id.chipHistVoid) currentFilter = TransactionRepository.HistoryFilter.VOIDED;
                else currentFilter = TransactionRepository.HistoryFilter.TODAY;
            }
            loadData();
        });

        Integer initVer = viewModel.getDataVersion().getValue();
        lastObservedDataVersion = initVer != null ? initVer : 0;
        viewModel.getDataVersion().observe(getViewLifecycleOwner(), v -> {
            int ver = v != null ? v : 0;
            if (ver == lastObservedDataVersion) return;
            lastObservedDataVersion = ver;
            loadData();
        });
        switchMode(false);
    }

    private void attachAdapterIfNeeded(@NonNull RecyclerView.Adapter<?> target) {
        if (rvList.getAdapter() != target) {
            rvList.setAdapter(target);
        }
    }

    private void trackSheet(@NonNull BottomSheetDialog sheet) {
        if (activeSheet != null && activeSheet.isShowing()) {
            activeSheet.dismiss();
        }
        activeSheet = sheet;
        sheet.setOnDismissListener(d -> {
            if (activeSheet == sheet) activeSheet = null;
        });
    }

    private void switchMode(boolean kasbonMode) {
        isKasbonMode = kasbonMode;
        detailSeq.incrementAndGet();
        int activeBg = requireContext().getColor(R.color.dokan_primary);
        int activeFg = requireContext().getColor(R.color.dokan_on_primary);
        int inactiveFg = requireContext().getColor(R.color.dokan_muted_on_soft);

        if (isKasbonMode) {
            btnModeKasbon.setBackgroundTintList(ColorStateList.valueOf(activeBg));
            btnModeKasbon.setTextColor(activeFg);
            btnModeHistory.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
            btnModeHistory.setTextColor(inactiveFg);
            scrollHistoryFilter.setVisibility(View.GONE);
            heroHistoryPulseCard.setVisibility(View.GONE);
            heroKasbonCard.setVisibility(View.VISIBLE);
            attachAdapterIfNeeded(kasbonAdapter);
        } else {
            btnModeHistory.setBackgroundTintList(ColorStateList.valueOf(activeBg));
            btnModeHistory.setTextColor(activeFg);
            btnModeKasbon.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
            btnModeKasbon.setTextColor(inactiveFg);
            scrollHistoryFilter.setVisibility(View.VISIBLE);
            heroHistoryPulseCard.setVisibility(View.VISIBLE);
            heroKasbonCard.setVisibility(View.GONE);
            attachAdapterIfNeeded(isReturFilter ? returnLogAdapter : trxAdapter);
        }
        loadData();
    }

    private void showDetailPlaceholder(@NonNull String title, @NonNull String subtitle) {
        if (detailHost == null || !isAdded()) return;
        detailHost.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        TextView tv = new TextView(requireContext());
        tv.setGravity(Gravity.CENTER);
        int pad = (int) (24 * d);
        tv.setPadding(pad, pad, pad, pad);
        tv.setText(title + "\n\n" + subtitle);
        tv.setTextColor(requireContext().getColor(R.color.dokan_muted));
        tv.setTextSize(13f);
        detailHost.addView(tv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void loadData() {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;
        final long seq = loadSeq.incrementAndGet();
        if (progressLoading != null) progressLoading.setVisibility(View.VISIBLE);

        if (!isKasbonMode && isReturFilter) {
            attachAdapterIfNeeded(returnLogAdapter);
            viewModel.runIo(() -> {
                List<StockPriceLogEntity> logs = viewModel.getDatabase().stockLogDao()
                        .getRecentByAction(store.storeId, PosConstants.StockActionType.RETUR, 60);
                Set<String> productIds = new LinkedHashSet<>();
                for (StockPriceLogEntity l : logs) {
                    if (l.productId != null && !l.productId.isEmpty()) {
                        productIds.add(l.productId);
                    }
                }
                Map<String, String> productNames = new HashMap<>();
                if (!productIds.isEmpty()) {
                    List<ProductEntity> prods = ChunkedQuery.fetchInChunks(
                            productIds, viewModel.getDatabase().productDao()::getProductsByIds);
                    for (ProductEntity p : prods) {
                        productNames.put(p.productId, p.name);
                    }
                }
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null || seq != loadSeq.get()) return;
                    if (progressLoading != null) progressLoading.setVisibility(View.GONE);
                    tvHistoryPulseLabel.setText("Catatan retur barang");
                    tvHistoryPulseOmzet.setText(logs.size() + " kejadian");
                    tvHistoryPulseCounts.setText("BR-02");
                    returnLogAdapter.submitList(logs, productNames);
                    boolean empty = logs.isEmpty();
                    if (panelEmpty != null) panelEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
                    if (btnShowMonth != null) btnShowMonth.setVisibility(View.GONE);
                    tvEmpty.setText("Belum ada catatan retur barang.");
                    showDetailPlaceholder("Catatan retur barang",
                            "Retur dari tab Buku Stok tersimpan permanen di log audit tanpa menghapus riwayat penjualan.");
                });
            });
            return;
        }

        if (!isKasbonMode) {
            attachAdapterIfNeeded(trxAdapter);
            final TransactionRepository.HistoryFilter filter = currentFilter;
            viewModel.runIo(() -> {
                List<TransactionRepository.TransactionSummary> rows =
                        viewModel.getTransactionRepo().getTransactions(store.storeId, filter);
                long completedTotal = 0L;
                int completedCount = 0;
                int voidCount = 0;
                for (TransactionRepository.TransactionSummary r : rows) {
                    if (PosConstants.TransactionStatus.VOID.equals(r.transaction.status)) {
                        voidCount++;
                    } else {
                        completedCount++;
                        completedTotal += r.transaction.totalAmount;
                    }
                }
                final long fOmzet = completedTotal;
                final int fOk = completedCount;
                final int fVoid = voidCount;
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null || seq != loadSeq.get()) return;
                    if (progressLoading != null) progressLoading.setVisibility(View.GONE);
                    tvHistoryPulseLabel.setText("Omzet (" + filter.label + ")");
                    tvHistoryPulseOmzet.setText(CurrencyFormatter.formatRupiah(fOmzet));
                    tvHistoryPulseCounts.setText(fOk + " / " + fVoid);

                    trxAdapter.submitList(rows);
                    boolean empty = rows.isEmpty();
                    if (panelEmpty != null) panelEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
                    if (btnShowMonth != null) {
                        btnShowMonth.setVisibility(empty && filter != TransactionRepository.HistoryFilter.MONTH
                                ? View.VISIBLE : View.GONE);
                    }
                    tvEmpty.setText("Belum ada transaksi pada filter \"" + filter.label + "\".");

                    if (detailHost != null) {
                        if (rows.isEmpty()) {
                            selectedTrxId = null;
                            trxAdapter.setSelectedTrxId(null);
                            showDetailPlaceholder("Belum ada transaksi terpilih",
                                    "Pilih transaksi dari daftar kiri untuk melihat detail nota dan opsi Void.");
                        } else {
                            TransactionRepository.TransactionSummary pick = rows.get(0);
                            if (selectedTrxId != null) {
                                for (TransactionRepository.TransactionSummary r : rows) {
                                    if (selectedTrxId.equals(r.transaction.trxId)) {
                                        pick = r;
                                        break;
                                    }
                                }
                            }
                            selectedTrxId = pick.transaction.trxId;
                            trxAdapter.setSelectedTrxId(selectedTrxId);
                            loadTransactionIntoPane(pick.transaction.trxId, false);
                        }
                    }
                });
            });
        } else {
            attachAdapterIfNeeded(kasbonAdapter);
            viewModel.runIo(() -> {
                List<TransactionRepository.KasbonWithDetails> records =
                        viewModel.getTransactionRepo().getKasbonRecords(store.storeId, false);
                long totalUnpaid = 0L;
                int unpaidCount = 0;
                for (TransactionRepository.KasbonWithDetails k : records) {
                    long rem = k.getRemainingDebt();
                    if (rem > 0L) {
                        totalUnpaid += rem;
                        unpaidCount++;
                    }
                }
                final long finalTotalUnpaid = totalUnpaid;
                final int finalUnpaidCount = unpaidCount;
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null || seq != loadSeq.get()) return;
                    if (progressLoading != null) progressLoading.setVisibility(View.GONE);
                    kasbonAdapter.submitList(records);
                    boolean empty = records.isEmpty();
                    if (panelEmpty != null) panelEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
                    if (btnShowMonth != null) btnShowMonth.setVisibility(View.GONE);
                    tvEmpty.setText("Belum ada catatan kasbon pelanggan.");
                    tvKasbonHeroAmount.setText(CurrencyFormatter.formatRupiah(finalTotalUnpaid));
                    tvKasbonBanner.setText(finalUnpaidCount + " pelanggan belum lunas · Total catatan: " + records.size());

                    if (detailHost != null) {
                        if (records.isEmpty()) {
                            selectedKasbonId = null;
                            kasbonAdapter.setSelectedKasbonId(null);
                            showDetailPlaceholder("Belum ada kartu kasbon",
                                    "Transaksi dengan metode Kasbon di Meja Kasir akan tampil di sini.");
                        } else {
                            TransactionRepository.KasbonWithDetails pick = records.get(0);
                            if (selectedKasbonId != null) {
                                for (TransactionRepository.KasbonWithDetails k : records) {
                                    if (selectedKasbonId.equals(k.record.kasbonId)) {
                                        pick = k;
                                        break;
                                    }
                                }
                            }
                            selectedKasbonId = pick.record.kasbonId;
                            kasbonAdapter.setSelectedKasbonId(selectedKasbonId);
                            renderKasbonInPane(pick);
                        }
                    }
                });
            });
        }
    }

    private void openTransactionDetail(@NonNull TransactionRepository.TransactionSummary summary) {
        selectedTrxId = summary.transaction.trxId;
        if (detailHost != null) {
            trxAdapter.setSelectedTrxId(selectedTrxId);
            loadTransactionIntoPane(selectedTrxId, false);
        } else {
            loadTransactionIntoPane(selectedTrxId, true);
        }
    }

    private void loadTransactionIntoPane(@NonNull String trxId, boolean asBottomSheet) {
        final long dSeq = detailSeq.incrementAndGet();
        viewModel.runIo(() -> {
            TransactionRepository.TransactionDetail detail =
                    viewModel.getTransactionRepo().getTransactionDetail(trxId);
            if (detail == null) return;
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null || dSeq != detailSeq.get() || isKasbonMode) return;
                if (asBottomSheet || detailHost == null) {
                    BottomSheetDialog sheet = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
                    trackSheet(sheet);
                    View v = LayoutInflater.from(requireContext()).inflate(R.layout.view_trx_detail_panel, null, false);
                    bindTransactionDetailView(v, detail, sheet::dismiss);
                    sheet.setContentView(v);
                    sheet.show();
                } else {
                    detailHost.removeAllViews();
                    View v = LayoutInflater.from(requireContext()).inflate(R.layout.view_trx_detail_panel, detailHost, false);
                    bindTransactionDetailView(v, detail, null);
                    detailHost.addView(v);
                }
            });
        });
    }

    private void bindTransactionDetailView(
            @NonNull View root,
            @NonNull TransactionRepository.TransactionDetail detail,
            @Nullable Runnable onDismissAfterVoid) {
        UserEntity user = viewModel.getUserValue();
        boolean isMaster = user != null && RbacGuard.canVoidTransaction(user.role);
        boolean isVoid = PosConstants.TransactionStatus.VOID.equals(detail.transaction.status);
        boolean canVoid = isMaster && !isVoid;

        TextView tvInvoice = root.findViewById(R.id.tvDetailInvoiceNo);
        TextView tvBadge = root.findViewById(R.id.tvDetailStatusBadge);
        TextView tvBody = root.findViewById(R.id.tvDetailReceiptBody);
        TextView tvMeta = root.findViewById(R.id.tvDetailMetaNotice);
        MaterialButton btnOpenVoid = root.findViewById(R.id.btnDetailOpenVoid);
        View panelInlineVoid = root.findViewById(R.id.panelInlineVoidBox);
        TextInputEditText etVoidReason = root.findViewById(R.id.etInlineVoidReason);
        TextView tvVoidErr = root.findViewById(R.id.tvInlineVoidError);
        TextView tvKasirReadOnly = root.findViewById(R.id.tvDetailKasirReadOnly);

        tvInvoice.setText(detail.transaction.invoiceNo);
        tvBadge.setText(isVoid ? "Void" : "Selesai");
        tvBadge.setBackgroundResource(isVoid ? R.drawable.bg_badge_danger : R.drawable.bg_badge_success);
        tvBadge.setTextColor(requireContext().getColor(
                isVoid ? R.color.dokan_danger_on_bg : R.color.dokan_success));

        String waReceipt = ReceiptFormatter.formatWhatsAppReceipt(detail.toCheckoutReceipt());
        StringBuilder body = new StringBuilder(waReceipt);
        if (isVoid) {
            body.append("\n\n[STATUS: VOID]\nAlasan: ").append(detail.transaction.voidReason);
            if (detail.voidByUserName != null) body.append("\nOleh  : ").append(detail.voidByUserName);
        }
        tvBody.setText(body.toString());

        byte[] escPos = ReceiptFormatter.buildEscPosBytes(detail.toCheckoutReceipt(), null);
        tvMeta.setText("Status: " + detail.transaction.status
                + " · ESC/POS (" + detail.store.paperSize + "mm): " + escPos.length + " bytes");

        root.findViewById(R.id.btnDetailReprint).setOnClickListener(v ->
                Toast.makeText(requireContext(),
                        "Payload cetak ulang ESC/POS " + detail.store.paperSize + "mm (" + escPos.length + " bytes) siap.",
                        Toast.LENGTH_SHORT).show());
        root.findViewById(R.id.btnDetailShareWa).setOnClickListener(v ->
                shareText("Struk " + detail.transaction.invoiceNo, waReceipt));

        btnOpenVoid.setVisibility(canVoid ? View.VISIBLE : View.GONE);
        panelInlineVoid.setVisibility(View.GONE);
        tvKasirReadOnly.setVisibility(!isVoid && !isMaster ? View.VISIBLE : View.GONE);

        btnOpenVoid.setOnClickListener(v -> {
            btnOpenVoid.setVisibility(View.GONE);
            panelInlineVoid.setVisibility(View.VISIBLE);
            tvVoidErr.setVisibility(View.GONE);
        });
        root.findViewById(R.id.btnCancelInlineVoid).setOnClickListener(v -> {
            panelInlineVoid.setVisibility(View.GONE);
            btnOpenVoid.setVisibility(View.VISIBLE);
        });
        View btnConfirmVoid = root.findViewById(R.id.btnConfirmInlineVoid);
        final boolean[] voidInFlight = {false};
        btnConfirmVoid.setOnClickListener(v -> {
            if (user == null || voidInFlight[0]) return;
            String reason = etVoidReason.getText() != null ? etVoidReason.getText().toString().trim() : "";
            if (reason.length() < 5) {
                tvVoidErr.setText("Alasan Void wajib diisi minimal 5 karakter.");
                tvVoidErr.setVisibility(View.VISIBLE);
                return;
            }
            tvVoidErr.setVisibility(View.GONE);
            voidInFlight[0] = true;
            btnConfirmVoid.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    viewModel.getTransactionRepo().voidTransaction(
                            detail.transaction.trxId, user.userId, user.role, reason);
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                            "VOID berhasil: " + detail.transaction.invoiceNo, false);
                    viewModel.notifyDataChanged();
                    mainHandler.post(() -> {
                        voidInFlight[0] = false;
                        if (!isAdded() || getView() == null) return;
                        Toast.makeText(requireContext(),
                                "Transaksi di-VOID & stok telah dikembalikan (VOID_RESTORE).",
                                Toast.LENGTH_LONG).show();
                        if (onDismissAfterVoid != null) onDismissAfterVoid.run();
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        voidInFlight[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnConfirmVoid.setEnabled(true);
                        tvVoidErr.setText(e.getMessage());
                        tvVoidErr.setVisibility(View.VISIBLE);
                    });
                }
            });
        });
    }

    private void openKasbonDetail(@NonNull TransactionRepository.KasbonWithDetails kasbon) {
        selectedKasbonId = kasbon.record.kasbonId;
        if (detailHost != null) {
            kasbonAdapter.setSelectedKasbonId(selectedKasbonId);
            renderKasbonInPane(kasbon);
        } else {
            showKasbonPaymentSheet(kasbon);
        }
    }

    private void renderKasbonInPane(@NonNull TransactionRepository.KasbonWithDetails kasbon) {
        if (detailHost == null || !isAdded()) return;
        detailSeq.incrementAndGet();
        detailHost.removeAllViews();
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_kasbon_payment, detailHost, false);
        bindKasbonPaymentView(view, kasbon);
        detailHost.addView(view);
    }

    private void showKasbonPaymentSheet(@NonNull TransactionRepository.KasbonWithDetails initialKasbon) {
        BottomSheetDialog sheet = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        trackSheet(sheet);
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_kasbon_payment, null, false);
        bindKasbonPaymentView(view, initialKasbon);
        sheet.setContentView(view);
        sheet.show();
    }

    private void bindKasbonPaymentView(
            @NonNull View view,
            @NonNull TransactionRepository.KasbonWithDetails initialKasbon) {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;

        TextView tvSummary = view.findViewById(R.id.tvKasbonDialogSummary);
        TextView tvHeroRemain = view.findViewById(R.id.tvKasbonDialogHeroRemain);
        ChipGroup chipGroupQuick = view.findViewById(R.id.chipGroupKasbonQuickAmounts);
        TextInputEditText etAmount = view.findViewById(R.id.etKasbonPayAmount);
        View btnFullShortcut = view.findViewById(R.id.btnKasbonPayFullShortcut);
        ChipGroup chipMethod = view.findViewById(R.id.chipGroupKasbonMethod);
        TextInputEditText etNote = view.findViewById(R.id.etKasbonPayNote);
        TextView tvAfterPreview = view.findViewById(R.id.tvKasbonAfterPreview);
        MaterialButton btnSubmit = view.findViewById(R.id.btnKasbonSubmitPay);
        TextView tvHistory = view.findViewById(R.id.tvKasbonHistoryList);

        final TransactionRepository.KasbonWithDetails[] currentHolder = {initialKasbon};

        Runnable renderQuickChips = () -> {
            if (chipGroupQuick == null) return;
            chipGroupQuick.removeAllViews();
            long rem = currentHolder[0].getRemainingDebt();
            if (rem <= 0L) {
                chipGroupQuick.setVisibility(View.GONE);
                return;
            }
            chipGroupQuick.setVisibility(View.VISIBLE);
            float density = getResources().getDisplayMetrics().density;
            float radius = getResources().getDimension(R.dimen.radius_input);
            long[] presets = {20_000L, 50_000L, rem};
            for (int i = 0; i < presets.length; i++) {
                long amt = presets[i];
                if (i < 2 && amt >= rem) continue;
                Chip chip = new Chip(requireContext());
                chip.setId(View.generateViewId());
                chip.setText(i == 2
                        ? "Lunasi (" + CurrencyFormatter.formatRupiah(amt) + ")"
                        : CurrencyFormatter.formatRupiah(amt));
                chip.setCheckable(false);
                chip.setEnsureMinTouchTargetSize(true);
                chip.setChipMinHeight(40f * density);
                chip.setShapeAppearanceModel(ShapeAppearanceModel.builder().setAllCornerSizes(radius).build());
                chip.setChipBackgroundColor(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_panel_soft)));
                chip.setChipStrokeColor(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_border)));
                chip.setChipStrokeWidth(density);
                chip.setTextColor(requireContext().getColor(R.color.dokan_text));
                chip.setFontFeatureSettings("tnum");
                chip.setOnClickListener(v -> etAmount.setText(String.valueOf(amt)));
                chipGroupQuick.addView(chip);
            }
        };

        Runnable renderSheetData = () -> {
            TransactionRepository.KasbonWithDetails k = currentHolder[0];
            long remaining = k.getRemainingDebt();
            tvSummary.setText(k.record.customerName + " · " + k.transaction.invoiceNo
                    + "\nTotal utang: " + CurrencyFormatter.formatRupiah(k.record.totalDebt)
                    + " · Sudah dibayar: " + CurrencyFormatter.formatRupiah(k.record.paidDebt));
            tvHeroRemain.setText(remaining == 0L
                    ? "STATUS: LUNAS (Rp0)"
                    : "Sisa: " + CurrencyFormatter.formatRupiah(remaining));
            tvHeroRemain.setTextColor(requireContext().getColor(
                    remaining == 0L ? R.color.dokan_success : R.color.dokan_danger));

            boolean isLunas = remaining <= 0L;
            btnSubmit.setEnabled(!isLunas);
            etAmount.setEnabled(!isLunas);
            btnFullShortcut.setEnabled(!isLunas);
            etAmount.setText(isLunas ? "0" : String.valueOf(remaining));
            renderQuickChips.run();

            if (k.payments.isEmpty()) {
                tvHistory.setText("Belum ada cicilan yang masuk.");
            } else {
                StringBuilder sb = new StringBuilder();
                for (TransactionRepository.KasbonPaymentDetail p : k.payments) {
                    sb.append("• ").append(ReceiptFormatter.formatReceiptTimestamp(p.payment.paidAt))
                            .append(" · ").append(CurrencyFormatter.formatRupiah(p.payment.amount))
                            .append(" (").append(p.payment.paymentMethod).append(")\n")
                            .append("  Diterima: ").append(p.receivedByUserName);
                    if (p.payment.note != null && !p.payment.note.isEmpty()) {
                        sb.append(" · ").append(p.payment.note);
                    }
                    sb.append('\n');
                }
                tvHistory.setText(sb.toString().trim());
            }
        };

        Runnable updateAfterPreview = () -> {
            long remaining = currentHolder[0].getRemainingDebt();
            Long parsed = CurrencyFormatter.parseRupiah(
                    etAmount.getText() != null ? etAmount.getText().toString() : "0");
            long pay = parsed == null ? 0L : Math.max(0L, parsed);
            long after = remaining - pay;
            if (after < 0L) {
                tvAfterPreview.setText("Nominal melebihi sisa piutang (" + CurrencyFormatter.formatRupiah(remaining) + ")");
                tvAfterPreview.setBackgroundResource(R.drawable.bg_badge_danger);
                tvAfterPreview.setTextColor(requireContext().getColor(R.color.dokan_danger_on_bg));
            } else if (after == 0L) {
                tvAfterPreview.setText("Sisa piutang setelah bayar: Rp0 · LUNAS");
                tvAfterPreview.setBackgroundResource(R.drawable.bg_badge_success);
                tvAfterPreview.setTextColor(requireContext().getColor(R.color.dokan_success));
            } else {
                tvAfterPreview.setText("Sisa piutang setelah bayar: " + CurrencyFormatter.formatRupiah(after));
                tvAfterPreview.setBackgroundResource(R.drawable.bg_badge_warning);
                tvAfterPreview.setTextColor(requireContext().getColor(R.color.dokan_warning));
            }
        };

        etAmount.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateAfterPreview.run(); }
        });

        btnFullShortcut.setOnClickListener(v -> etAmount.setText(String.valueOf(currentHolder[0].getRemainingDebt())));

        final boolean[] payingKasbon = {false};
        btnSubmit.setOnClickListener(v -> {
            if (payingKasbon[0]) return;
            UserEntity user = viewModel.getUserValue();
            if (user == null) return;
            Long parsed = CurrencyFormatter.parseRupiah(
                    etAmount.getText() != null ? etAmount.getText().toString() : "0");
            long amount = parsed == null ? 0L : parsed;
            String method = PosConstants.PaymentMethod.TUNAI;
            int checkedId = chipMethod.getCheckedChipId();
            if (checkedId == R.id.chipKasbonTransfer) method = PosConstants.PaymentMethod.TRANSFER;
            else if (checkedId == R.id.chipKasbonQris) method = PosConstants.PaymentMethod.QRIS;
            String note = etNote.getText() != null ? etNote.getText().toString().trim() : null;

            final String finalMethod = method;
            payingKasbon[0] = true;
            btnSubmit.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    TransactionRepository.KasbonWithDetails updated = viewModel.getTransactionRepo()
                            .recordKasbonPayment(
                                    store.storeId,
                                    currentHolder[0].record.kasbonId,
                                    amount,
                                    finalMethod,
                                    user.userId,
                                    note);
                    viewModel.notifyDataChanged();
                    mainHandler.post(() -> {
                        payingKasbon[0] = false;
                        if (!isAdded() || getView() == null) return;
                        currentHolder[0] = updated;
                        etNote.setText("");
                        renderSheetData.run();
                        updateAfterPreview.run();
                        Toast.makeText(requireContext(), "Cicilan kasbon tersimpan!", Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        payingKasbon[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnSubmit.setEnabled(currentHolder[0].getRemainingDebt() > 0L);
                        Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });

        view.findViewById(R.id.btnKasbonPrintProof).setOnClickListener(v -> {
            TransactionRepository.KasbonWithDetails k = currentHolder[0];
            byte[] escPos = KasbonReceiptFormatter.buildEscPosBytes(store, k, null, null);
            Toast.makeText(requireContext(),
                    "Bukti Bayar Kasbon ESC/POS (" + escPos.length + " bytes) siap cetak.",
                    Toast.LENGTH_SHORT).show();
        });

        view.findViewById(R.id.btnKasbonShareWa).setOnClickListener(v -> {
            TransactionRepository.KasbonWithDetails k = currentHolder[0];
            String proof = KasbonReceiptFormatter.formatPaymentProof(
                    store.storeName, k, null, store.receiptFooter);
            shareText("Bukti Kasbon " + k.record.customerName, proof);
        });

        renderSheetData.run();
        updateAfterPreview.run();
    }

    private void shareText(@NonNull String subject, @NonNull String text) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, subject);
            send.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(send, subject));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(requireContext(), "Tidak ada aplikasi untuk membagikan pesan.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (activeSheet != null && activeSheet.isShowing()) {
            activeSheet.dismiss();
        }
        activeSheet = null;
    }

    private static final class ReturnLogAdapter extends RecyclerView.Adapter<ReturnLogAdapter.VH> {
        private final List<StockPriceLogEntity> items = new ArrayList<>();
        private final Map<String, String> productNames = new HashMap<>();

        void submitList(@NonNull List<StockPriceLogEntity> next, @NonNull Map<String, String> names) {
            items.clear();
            items.addAll(next);
            productNames.clear();
            productNames.putAll(names);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_transaction, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            StockPriceLogEntity log = items.get(position);
            String prodName = productNames.getOrDefault(log.productId, "Produk");
            holder.tvInvoice.setText(prodName);
            holder.tvStatus.setText("Retur");
            holder.tvStatus.setBackgroundResource(R.drawable.bg_badge_danger);
            holder.tvStatus.setTextColor(holder.itemView.getContext().getColor(R.color.dokan_danger_on_bg));
            String note = (log.note == null || log.note.trim().isEmpty()) ? "Retur stok" : log.note;
            holder.tvMeta.setText(ReceiptFormatter.formatReceiptTimestamp(log.createdAt) + " · " + note);
            holder.tvMethod.setText("Aktor: " + log.actorRole);
            holder.tvTotal.setText(log.stockDelta + " unit");
            holder.tvTotal.setTextColor(holder.itemView.getContext().getColor(R.color.dokan_danger));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final TextView tvInvoice, tvStatus, tvMeta, tvMethod, tvTotal;
            VH(@NonNull View itemView) {
                super(itemView);
                tvInvoice = itemView.findViewById(R.id.tvTrxInvoice);
                tvStatus = itemView.findViewById(R.id.tvTrxStatus);
                tvMeta = itemView.findViewById(R.id.tvTrxMeta);
                tvMethod = itemView.findViewById(R.id.tvTrxMethod);
                tvTotal = itemView.findViewById(R.id.tvTrxTotal);
            }
        }
    }
}
