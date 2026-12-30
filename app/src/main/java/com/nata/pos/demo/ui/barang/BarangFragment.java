package com.nata.pos.demo.ui.barang;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.data.repository.InventoryRepository;
import com.nata.pos.core.domain.RbacGuard;
import com.nata.pos.core.service.KulakanFormatter;
import com.nata.pos.core.util.CsvParser;
import com.nata.pos.core.util.ProductWorkbook;
import java.io.BufferedInputStream;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.PosAppViewModel;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.BarcodeSheet;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;
import com.nata.pos.demo.ui.common.KasaUiHelper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.StringReader;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Modul 3: Stok, Import Massal, Tambah Barang, Kulakan & Stok Masuk/Retur (KASA Warm Slate).
 */
public class BarangFragment extends Fragment {
    private enum FilterMode { ALL, EMPTY, LOW_STOCK, EXPIRED, ARCHIVED }

    private PosAppViewModel viewModel;
    private final BarcodeSheet scanner = new BarcodeSheet(this);
    private InventoryProductAdapter adapter;
    private TextView tvSummaryCount;
    private MaterialButton btnKulakan;
    private MaterialCardView cardTriageEmpty, cardTriageLow, cardTriageExpired, cardTriageAll;
    private TextView tvTriageEmptyCount, tvTriageEmptyLabel;
    private TextView tvTriageLowCount, tvTriageLowLabel;
    private TextView tvTriageExpiredCount, tvTriageExpiredLabel;
    private TextView tvTriageAllCount, tvTriageAllLabel;
    private View panelArchiveBar;
    private TextView tvArchiveHint;
    private MaterialButton btnToggleArchive;
    private View progressLoading;
    private View panelEmpty;
    private TextView tvEmpty;
    private View btnSeedSample;
    private View btnResetFilter;
    private TextInputEditText etSearch;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicLong loadProductsSeq = new AtomicLong(0L);
    private final Runnable searchDebounceRunnable = this::loadProducts;
    private int lastObservedDataVersion = -1;
    private boolean isImportingCsv = false;
    private boolean isSeedingSample = false;
    @Nullable private Dialog activeDialog;
    @Nullable private BottomSheetDialog activeSheet;

    private String searchQuery = "";
    private FilterMode filterMode = FilterMode.ALL;

    private final ActivityResultLauncher<String[]> importCsvLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::importProductsFromCsvUri);

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_barang, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(PosAppViewModel.class);

        RecyclerView rv = view.findViewById(R.id.rvBarangList);
        tvSummaryCount = view.findViewById(R.id.tvBarangSummaryCount);
        btnKulakan = view.findViewById(R.id.btnBarangKulakan);
        cardTriageEmpty = view.findViewById(R.id.cardTriageEmpty);
        cardTriageLow = view.findViewById(R.id.cardTriageLow);
        cardTriageExpired = view.findViewById(R.id.cardTriageExpired);
        cardTriageAll = view.findViewById(R.id.cardTriageAll);
        tvTriageEmptyCount = view.findViewById(R.id.tvTriageEmptyCount);
        tvTriageEmptyLabel = view.findViewById(R.id.tvTriageEmptyLabel);
        tvTriageLowCount = view.findViewById(R.id.tvTriageLowCount);
        tvTriageLowLabel = view.findViewById(R.id.tvTriageLowLabel);
        tvTriageExpiredCount = view.findViewById(R.id.tvTriageExpiredCount);
        tvTriageExpiredLabel = view.findViewById(R.id.tvTriageExpiredLabel);
        tvTriageAllCount = view.findViewById(R.id.tvTriageAllCount);
        tvTriageAllLabel = view.findViewById(R.id.tvTriageAllLabel);
        panelArchiveBar = view.findViewById(R.id.panelBarangArchiveBar);
        tvArchiveHint = view.findViewById(R.id.tvBarangArchiveHint);
        btnToggleArchive = view.findViewById(R.id.btnToggleBarangArchive);
        progressLoading = view.findViewById(R.id.progressBarangLoading);
        panelEmpty = view.findViewById(R.id.panelBarangEmpty);
        tvEmpty = view.findViewById(R.id.tvBarangEmpty);
        btnSeedSample = view.findViewById(R.id.btnBarangSeedSample);
        btnResetFilter = view.findViewById(R.id.btnBarangResetFilter);

        adapter = new InventoryProductAdapter(new InventoryProductAdapter.Listener() {
            @Override public void onStockIn(@NonNull ProductWithUnits item) { showStockMovementSheet(item, false); }
            @Override public void onReturn(@NonNull ProductWithUnits item) { showStockMovementSheet(item, true); }
            @Override public void onEdit(@NonNull ProductWithUnits item) { showProductFormDialog(item); }
            @Override public void onArchiveToggle(@NonNull ProductWithUnits item) { toggleArchive(item); }
        });
        UserEntity curUser = viewModel.getUserValue();
        adapter.setShowCostPrice(curUser != null && RbacGuard.canAccessProfile(curUser.role));
        int spanCount = getResources().getInteger(R.integer.inventory_grid_columns);
        rv.setLayoutManager(spanCount > 1
                ? new GridLayoutManager(requireContext(), spanCount)
                : new LinearLayoutManager(requireContext()));
        rv.setAdapter(adapter);

        etSearch = view.findViewById(R.id.etBarangSearch);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                searchQuery = s != null ? s.toString().trim() : "";
                mainHandler.removeCallbacks(searchDebounceRunnable);
                mainHandler.postDelayed(searchDebounceRunnable, 180L);
            }
        });

        cardTriageEmpty.setOnClickListener(v -> { filterMode = FilterMode.EMPTY; loadProducts(); });
        cardTriageLow.setOnClickListener(v -> { filterMode = FilterMode.LOW_STOCK; loadProducts(); });
        cardTriageExpired.setOnClickListener(v -> { filterMode = FilterMode.EXPIRED; loadProducts(); });
        cardTriageAll.setOnClickListener(v -> { filterMode = FilterMode.ALL; loadProducts(); });
        btnToggleArchive.setOnClickListener(v -> {
            filterMode = (filterMode == FilterMode.ARCHIVED) ? FilterMode.ALL : FilterMode.ARCHIVED;
            loadProducts();
        });

        view.findViewById(R.id.btnBarangAdd).setOnClickListener(v -> showProductFormDialog(null));
        view.findViewById(R.id.btnBarangImport).setOnClickListener(v -> showImportMassalSheet());
        btnKulakan.setOnClickListener(v -> showKulakanSheet());
        btnSeedSample.setOnClickListener(v -> seedSampleProducts());
        if (btnResetFilter != null) {
            btnResetFilter.setOnClickListener(v -> {
                filterMode = FilterMode.ALL;
                if (etSearch != null && !searchQuery.isEmpty()) {
                    etSearch.setText("");
                } else {
                    loadProducts();
                }
            });
        }

        Integer initVer = viewModel.getDataVersion().getValue();
        lastObservedDataVersion = initVer != null ? initVer : 0;
        viewModel.getCurrentUser().observe(getViewLifecycleOwner(), u ->
                adapter.setShowCostPrice(u != null && RbacGuard.canAccessProfile(u.role)));
        viewModel.getDataVersion().observe(getViewLifecycleOwner(), v -> {
            int ver = v != null ? v : 0;
            if (ver == lastObservedDataVersion) return;
            lastObservedDataVersion = ver;
            loadProducts();
        });
        loadProducts();
    }

    private void styleTriageCards(int emptyCount, int lowCount, int expCount, int activeCount) {
        tvTriageEmptyCount.setText(String.valueOf(emptyCount));
        tvTriageLowCount.setText(String.valueOf(lowCount));
        tvTriageExpiredCount.setText(String.valueOf(expCount));
        tvTriageAllCount.setText(String.valueOf(activeCount));

        styleTriageCard(cardTriageEmpty, tvTriageEmptyCount, tvTriageEmptyLabel,
                filterMode == FilterMode.EMPTY, emptyCount > 0 ? R.color.dokan_danger : R.color.dokan_text);
        styleTriageCard(cardTriageLow, tvTriageLowCount, tvTriageLowLabel,
                filterMode == FilterMode.LOW_STOCK, lowCount > 0 ? R.color.dokan_warning : R.color.dokan_text);
        styleTriageCard(cardTriageExpired, tvTriageExpiredCount, tvTriageExpiredLabel,
                filterMode == FilterMode.EXPIRED, expCount > 0 ? R.color.dokan_warning : R.color.dokan_text);
        styleTriageCard(cardTriageAll, tvTriageAllCount, tvTriageAllLabel,
                filterMode == FilterMode.ALL, R.color.dokan_text);
    }

    private void styleTriageCard(
            @NonNull MaterialCardView card,
            @NonNull TextView tvCount,
            @NonNull TextView tvLabel,
            boolean active,
            int inactiveCountColorRes) {
        if (active) {
            card.setCardBackgroundColor(requireContext().getColor(R.color.dokan_primary));
            card.setStrokeColor(requireContext().getColor(R.color.dokan_primary));
            tvCount.setTextColor(requireContext().getColor(R.color.dokan_on_primary));
            tvLabel.setTextColor(requireContext().getColor(R.color.dokan_on_primary));
        } else {
            card.setCardBackgroundColor(requireContext().getColor(R.color.dokan_panel));
            card.setStrokeColor(requireContext().getColor(R.color.dokan_border));
            tvCount.setTextColor(requireContext().getColor(inactiveCountColorRes));
            tvLabel.setTextColor(requireContext().getColor(R.color.dokan_muted));
        }
    }

    private void loadProducts() {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;
        final long seq = loadProductsSeq.incrementAndGet();
        final String query = searchQuery;
        final FilterMode mode = filterMode;
        if (progressLoading != null && adapter.getItemCount() == 0) {
            progressLoading.setVisibility(View.VISIBLE);
        }

        viewModel.runIo(() -> {
            List<ProductEntity> allStoreProducts = viewModel.getDatabase().productDao().getAllProductsForStore(store.storeId);
            LocalDate today = LocalDate.now();
            int totalActive = 0;
            int emptyStockCount = 0;
            int lowOnlyCount = 0;
            int expCount = 0;
            int archivedCount = 0;
            for (ProductEntity p : allStoreProducts) {
                if (p.isArchived) {
                    archivedCount++;
                    continue;
                }
                totalActive++;
                if (p.stockQty <= 0) emptyStockCount++;
                else if (p.stockQty <= p.minStock) lowOnlyCount++;
                InventoryRepository.ExpiryStatus st =
                        InventoryRepository.evaluateExpiry(p.expiredDate, today, 30);
                if (st == InventoryRepository.ExpiryStatus.EXPIRED
                        || st == InventoryRepository.ExpiryStatus.NEAR_EXPIRY) {
                    expCount++;
                }
            }

            List<ProductWithUnits> result;
            if (mode == FilterMode.ARCHIVED) {
                List<ProductEntity> archived = new ArrayList<>();
                String qLower = query.toLowerCase(Locale.ROOT);
                for (ProductEntity p : allStoreProducts) {
                    if (!p.isArchived) continue;
                    if (qLower.isEmpty()
                            || p.name.toLowerCase(Locale.ROOT).contains(qLower)
                            || p.category.toLowerCase(Locale.ROOT).contains(qLower)
                            || (p.barcode != null && p.barcode.toLowerCase(Locale.ROOT).contains(qLower))) {
                        archived.add(p);
                    }
                }
                result = viewModel.getDatabase().productDao().attachUnits(archived);
            } else {
                List<ProductWithUnits> active = viewModel.getDatabase().productDao()
                        .searchProductsWithUnitsFts(store.storeId, query, -1);
                if (mode == FilterMode.EMPTY) {
                    result = new ArrayList<>();
                    for (ProductWithUnits pw : active) {
                        if (pw.product.stockQty <= 0) result.add(pw);
                    }
                } else if (mode == FilterMode.LOW_STOCK) {
                    result = new ArrayList<>();
                    for (ProductWithUnits pw : active) {
                        if (pw.product.stockQty > 0 && pw.product.stockQty <= pw.product.minStock) result.add(pw);
                    }
                } else if (mode == FilterMode.EXPIRED) {
                    result = new ArrayList<>();
                    for (ProductWithUnits pw : active) {
                        InventoryRepository.ExpiryStatus st =
                                InventoryRepository.evaluateExpiry(pw.product.expiredDate, today, 30);
                        if (st == InventoryRepository.ExpiryStatus.EXPIRED
                                || st == InventoryRepository.ExpiryStatus.NEAR_EXPIRY) {
                            result.add(pw);
                        }
                    }
                } else {
                    result = active;
                }
            }

            final int fTotalActive = totalActive;
            final int fEmpty = emptyStockCount;
            final int fLowOnly = lowOnlyCount;
            final int fNeedRestock = emptyStockCount + lowOnlyCount;
            final int fExp = expCount;
            final int fArchived = archivedCount;
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null || seq != loadProductsSeq.get()) return;
                if (progressLoading != null) progressLoading.setVisibility(View.GONE);
                styleTriageCards(fEmpty, fLowOnly, fExp, fTotalActive);
                tvSummaryCount.setText(fTotalActive + " produk aktif · " + fNeedRestock + " perlu kulakan"
                        + (fArchived > 0 ? " · " + fArchived + " arsip" : ""));
                btnKulakan.setText(fNeedRestock > 0 ? "Kulakan (" + fNeedRestock + ")" : "Kulakan");

                boolean showArchBar = fArchived > 0 || mode == FilterMode.ARCHIVED;
                panelArchiveBar.setVisibility(showArchBar ? View.VISIBLE : View.GONE);
                if (showArchBar) {
                    tvArchiveHint.setText(mode == FilterMode.ARCHIVED
                            ? "Menampilkan produk diarsipkan (soft-delete)"
                            : fArchived + " produk diarsipkan");
                    btnToggleArchive.setText(mode == FilterMode.ARCHIVED
                            ? "Kembali ke aktif"
                            : "Lihat arsip (" + fArchived + ")");
                }

                adapter.submitList(result);
                boolean empty = result.isEmpty();
                panelEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
                boolean isFiltered = mode != FilterMode.ALL || !query.isEmpty();
                btnSeedSample.setVisibility(empty && !isFiltered ? View.VISIBLE : View.GONE);
                if (btnResetFilter != null) {
                    btnResetFilter.setVisibility(empty && isFiltered ? View.VISIBLE : View.GONE);
                }
                if (empty) {
                    if (!query.isEmpty()) tvEmpty.setText("Tidak ditemukan barang untuk \"" + query + "\".");
                    else if (mode == FilterMode.EMPTY) tvEmpty.setText("Tidak ada barang yang habis saat ini.");
                    else if (mode == FilterMode.LOW_STOCK) tvEmpty.setText("Semua stok barang di atas batas minimum.");
                    else if (mode == FilterMode.EXPIRED) tvEmpty.setText("Tidak ada produk mendekati atau lewat kedaluwarsa.");
                    else if (mode == FilterMode.ARCHIVED) tvEmpty.setText("Belum ada barang yang diarsipkan.");
                    else tvEmpty.setText("Belum ada barang di katalog.");
                }
            });
        });
    }

    private void trackSheet(@NonNull BottomSheetDialog sheet) {
        if (activeSheet != null && activeSheet.isShowing()) activeSheet.dismiss();
        activeSheet = sheet;
        sheet.setOnDismissListener(d -> {
            if (activeSheet == sheet) activeSheet = null;
        });
    }

    private void trackDialog(@NonNull Dialog dialog) {
        if (activeDialog != null && activeDialog.isShowing()) activeDialog.dismiss();
        activeDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (activeDialog == dialog) activeDialog = null;
        });
    }

    /** Modul 3: Import Barang Massal via Template CSV & Impor File SAF. */
    private void showImportMassalSheet() {
        if (!isAdded()) return;
        BottomSheetDialog sheet = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        trackSheet(sheet);
        View v = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_import_barang, null, false);
        sheet.setContentView(v);

        v.findViewById(R.id.btnImportDownloadTemplate).setOnClickListener(btn -> {
            String templateCsv = "nama,barcode,kategori,satuan_dasar,hpp,harga_jual,stok,min_stok,expired_date\n"
                    + "Indomie Goreng Original,8998866200011,Mie Instan,Pcs,2800,3500,80,10,\n"
                    + "Minyak Goreng 1L,8991002101012,Sembako,Botol,15500,18000,24,6,2027-06-30\n"
                    + "Teh Botol 450ml,,Minuman,Botol,4200,5500,30,8,\n";
            try {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/csv");
                send.putExtra(Intent.EXTRA_SUBJECT, "Template Import Barang KASA POS.csv");
                send.putExtra(Intent.EXTRA_TEXT, templateCsv);
                startActivity(Intent.createChooser(send, "Bagikan / Simpan Template CSV"));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(requireContext(), "Tidak ada aplikasi untuk membagikan template CSV.", Toast.LENGTH_SHORT).show();
            }
        });

        v.findViewById(R.id.btnImportPickFile).setOnClickListener(btn -> {
            if (isImportingCsv) return;
            sheet.dismiss();
            try {
                importCsvLauncher.launch(new String[]{"text/csv", "text/comma-separated-values", "text/plain",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel"});
            } catch (ActivityNotFoundException e) {
                Toast.makeText(requireContext(), "Perangkat tidak memiliki aplikasi pemilih berkas.", Toast.LENGTH_SHORT).show();
            }
        });
        sheet.show();
    }

    private void importProductsFromCsvUri(@Nullable Uri uri) {
        if (uri == null || !isAdded() || isImportingCsv) return;
        StoreEntity store = viewModel.getStoreValue();
        UserEntity user = viewModel.getUserValue();
        if (store == null || user == null) return;

        final Context appContext = requireContext().getApplicationContext();
        isImportingCsv = true;
        viewModel.runIo(() -> {
            int imported = 0;
            int skipped = 0;
            try (InputStream in = appContext.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalStateException("File tidak dapat dibuka.");
                BufferedInputStream input = new BufferedInputStream(in);
                input.mark(4);
                int firstByte = input.read();
                int secondByte = input.read();
                input.reset();
                if (firstByte == 0xD0 && secondByte == 0xCF) {
                    throw new java.io.IOException("Simpan file .xls sebagai .xlsx atau CSV.");
                }
                boolean excel = firstByte == 'P' && secondByte == 'K';
                java.util.Iterator<List<String>> sheet = excel
                        ? ProductWorkbook.read(input, appContext.getCacheDir(), PosAppViewModel.MAX_IMPORT_FILE_BYTES).iterator()
                        : null;
                BufferedReader csv = excel ? null : new BufferedReader(new StringReader(
                        PosAppViewModel.readUtf8Bounded(input, PosAppViewModel.MAX_IMPORT_FILE_BYTES)));
                boolean first = true;
                while (true) {
                    List<String> cols;
                    if (sheet != null) {
                        if (!sheet.hasNext()) break;
                        cols = sheet.next();
                    } else {
                        String line = csv.readLine();
                        if (line == null) break;
                        String trimmed = CsvParser.stripBom(line).trim();
                        if (trimmed.isEmpty()) continue;
                        cols = CsvParser.parseLine(trimmed);
                    }
                    if (first && CsvParser.isProductImportHeader(cols)) {
                        first = false;
                        continue;
                    }
                    first = false;
                    if (cols.size() < 6) {
                        skipped++;
                        continue;
                    }
                    try {
                        String name = cols.get(0);
                        String barcode = cols.get(1);
                        String category = cols.get(2).isEmpty() ? "Umum" : cols.get(2);
                        String baseUnit = cols.get(3).isEmpty() ? "Pcs" : cols.get(3);
                        long cost = importAmount(cols.get(4));
                        long sell = importAmount(cols.get(5));
                        int stock = cols.size() > 6 && !cols.get(6).isEmpty() ? Math.toIntExact(importAmount(cols.get(6))) : 0;
                        int minStock = cols.size() > 7 && !cols.get(7).isEmpty() ? Math.toIntExact(importAmount(cols.get(7))) : 5;
                        String exp = cols.size() > 8 ? cols.get(8) : "";

                        viewModel.getInventoryRepo().saveProduct(new InventoryRepository.SaveProductInput(
                                store.storeId, user.userId, user.role, null,
                                name, barcode.isEmpty() ? null : barcode, category, baseUnit,
                                cost, sell, stock, minStock, exp.isEmpty() ? null : exp, null));
                        imported++;
                    } catch (Exception rowErr) {
                        skipped++;
                    }
                }
                final int okCount = imported;
                final int skipCount = skipped;
                KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                        "Impor barang: " + okCount + " berhasil, " + skipCount + " dilewati", false);
                if (okCount > 0) {
                    viewModel.notifyDataChanged();
                }
                mainHandler.post(() -> {
                    isImportingCsv = false;
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(),
                            "Import selesai: " + okCount + " barang masuk"
                                    + (skipCount > 0 ? " (" + skipCount + " dilewati)" : ""),
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ASYNC, "Impor gagal: " + e.getMessage(), true);
                mainHandler.post(() -> {
                    isImportingCsv = false;
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(), "Gagal impor: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void seedSampleProducts() {
        if (isSeedingSample) return;
        StoreEntity store = viewModel.getStoreValue();
        UserEntity user = viewModel.getUserValue();
        if (store == null || user == null) return;

        isSeedingSample = true;
        if (btnSeedSample != null) btnSeedSample.setEnabled(false);
        viewModel.runIo(() -> {
            try {
                InventoryRepository repo = viewModel.getInventoryRepo();
                repo.saveProduct(new InventoryRepository.SaveProductInput(
                        store.storeId, user.userId, user.role, null,
                        "Indomie Goreng Original", "8998866200011", "Mie Instan", "Pcs",
                        2_800L, 3_500L, 80, 10, null,
                        Collections.singletonList(new InventoryRepository.ProductUnitDraft(null, "Dus", 40, 130_000L))));
                repo.saveProduct(new InventoryRepository.SaveProductInput(
                        store.storeId, user.userId, user.role, null,
                        "Minyak Goreng 1L", "8991002101012", "Sembako", "Botol",
                        15_500L, 18_000L, 24, 6, null,
                        Collections.singletonList(new InventoryRepository.ProductUnitDraft(null, "Dus", 12, 205_000L))));
                repo.saveProduct(new InventoryRepository.SaveProductInput(
                        store.storeId, user.userId, user.role, null,
                        "Beras Pandan Wangi 5kg", "8993001005001", "Sembako", "Karung",
                        62_000L, 70_000L, 4, 5, null, null));

                viewModel.notifyDataChanged();
                mainHandler.post(() -> {
                    isSeedingSample = false;
                    if (!isAdded() || getView() == null) return;
                    if (btnSeedSample != null) btnSeedSample.setEnabled(true);
                    Toast.makeText(requireContext(), "3 produk contoh berhasil ditambahkan!", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    isSeedingSample = false;
                    if (!isAdded() || getView() == null) return;
                    if (btnSeedSample != null) btnSeedSample.setEnabled(true);
                    Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /** Modul 3: Form Tambah / Edit Barang dengan 3 kartu terkelompok & dual CTA. */
    private void showProductFormDialog(@Nullable ProductWithUnits existing) {
        View form = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_product_form, null, false);
        TextInputEditText etName = form.findViewById(R.id.etFormProdName);
        TextInputLayout tilBarcode = form.findViewById(R.id.tilFormProdBarcode);
        TextInputEditText etBarcode = form.findViewById(R.id.etFormProdBarcode);
        TextInputEditText etCategory = form.findViewById(R.id.etFormProdCategory);
        TextInputEditText etCost = form.findViewById(R.id.etFormProdCost);
        TextInputEditText etSell = form.findViewById(R.id.etFormProdSell);
        TextInputEditText etBaseUnit = form.findViewById(R.id.etFormProdBaseUnit);
        TextInputEditText etStock = form.findViewById(R.id.etFormProdStock);
        TextInputEditText etMinStock = form.findViewById(R.id.etFormProdMinStock);
        TextInputEditText etExpiry = form.findViewById(R.id.etFormProdExpiry);
        LinearLayout containerExtra = form.findViewById(R.id.containerExtraUnits);
        MaterialButton btnSaveAddMore = form.findViewById(R.id.btnFormSaveAndAddMore);
        MaterialButton btnSaveFinish = form.findViewById(R.id.btnFormSaveAndFinish);

        if (tilBarcode != null) {
            tilBarcode.setEndIconOnClickListener(v -> scanner.show(false, (view, code) -> {
                etBarcode.setText(code);
                scanner.dismiss();
            }, view -> ((TextView) view.findViewById(R.id.btnScannerSubmit)).setText("Gunakan")));
        }

        List<ExtraUnitRow> extraRows = new ArrayList<>();
        form.findViewById(R.id.btnFormAddExtraUnit)
                .setOnClickListener(v -> addExtraUnitRow(containerExtra, extraRows, null, "", "", ""));

        if (existing != null) {
            ProductEntity p = existing.product;
            etName.setText(p.name);
            etBarcode.setText(p.barcode != null ? p.barcode : "");
            etCategory.setText(p.category);
            etCost.setText(String.valueOf(p.costPrice));
            etSell.setText(String.valueOf(p.sellPrice));
            etBaseUnit.setText(p.baseUnit);
            etStock.setText(String.valueOf(p.stockQty));
            etMinStock.setText(String.valueOf(p.minStock));
            etExpiry.setText(p.expiredDate != null ? p.expiredDate : "");
            for (ProductUnitEntity u : existing.units) {
                if (!u.isBase) {
                    addExtraUnitRow(containerExtra, extraRows, u.unitId,
                            u.unitName, String.valueOf(u.conversionQty), String.valueOf(u.unitPrice));
                }
            }
            btnSaveAddMore.setVisibility(View.GONE);
            btnSaveFinish.setText("Simpan Perubahan");
        }

        Dialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existing == null ? "Tambah Barang Baru" : "Ubah Barang")
                .setView(form)
                .setNegativeButton(R.string.action_cancel, null)
                .create();
        trackDialog(dialog);

        final boolean[] savingProduct = {false};
        View.OnClickListener handleSave = v -> {
            if (savingProduct[0]) return;
            boolean addMore = (v.getId() == R.id.btnFormSaveAndAddMore);
            StoreEntity store = viewModel.getStoreValue();
            UserEntity user = viewModel.getUserValue();
            if (store == null || user == null) return;

            try {
                List<InventoryRepository.ProductUnitDraft> drafts = new ArrayList<>();
                for (ExtraUnitRow row : extraRows) {
                    String uName = row.etUnitName.getText().toString().trim();
                    String convStr = row.etConv.getText().toString().trim();
                    String priceStr = row.etPrice.getText().toString().trim();
                    if (uName.isEmpty() && convStr.isEmpty() && priceStr.isEmpty()) continue;
                    drafts.add(new InventoryRepository.ProductUnitDraft(
                            row.unitId, uName, (int) parseRawLong(convStr), parseRawLong(priceStr)));
                }

                InventoryRepository.SaveProductInput input = new InventoryRepository.SaveProductInput(
                        store.storeId, user.userId, user.role,
                        existing != null ? existing.product.productId : null,
                        readText(etName), readText(etBarcode), readText(etCategory), readText(etBaseUnit),
                        parseLongOrZero(etCost), parseLongOrZero(etSell),
                        (int) parseLongOrZero(etStock), (int) parseLongOrZero(etMinStock),
                        readText(etExpiry), drafts);

                savingProduct[0] = true;
                btnSaveAddMore.setEnabled(false);
                btnSaveFinish.setEnabled(false);

                viewModel.runIo(() -> {
                    try {
                        viewModel.getInventoryRepo().saveProduct(input);
                        viewModel.notifyDataChanged();
                        mainHandler.post(() -> {
                            savingProduct[0] = false;
                            if (!isAdded() || getView() == null) return;
                            btnSaveAddMore.setEnabled(true);
                            btnSaveFinish.setEnabled(true);
                            Toast.makeText(requireContext(),
                                    "Barang tersimpan & log audit tercatat.", Toast.LENGTH_SHORT).show();
                            if (addMore) {
                                etName.setText("");
                                etBarcode.setText("");
                                etCost.setText("");
                                etSell.setText("");
                                etStock.setText("0");
                                etExpiry.setText("");
                                containerExtra.removeAllViews();
                                extraRows.clear();
                                etName.requestFocus();
                            } else {
                                dialog.dismiss();
                            }
                        });
                    } catch (Exception e) {
                        mainHandler.post(() -> {
                            savingProduct[0] = false;
                            if (!isAdded() || getView() == null) return;
                            btnSaveAddMore.setEnabled(true);
                            btnSaveFinish.setEnabled(true);
                            Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                        });
                    }
                });
            } catch (Exception e) {
                Toast.makeText(requireContext(), "Input tidak valid: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        };

        btnSaveAddMore.setOnClickListener(handleSave);
        btnSaveFinish.setOnClickListener(handleSave);
        dialog.show();
    }

    private void addExtraUnitRow(
            @NonNull LinearLayout container,
            @NonNull List<ExtraUnitRow> rows,
            @Nullable String unitId,
            @NonNull String name,
            @NonNull String conv,
            @NonNull String price) {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout rowLayout = new LinearLayout(requireContext());
        rowLayout.setOrientation(LinearLayout.HORIZONTAL);
        rowLayout.setPadding(0, (int) (6 * d), 0, (int) (6 * d));

        int hPad = (int) (10 * d);
        int minH = (int) (48 * d);
        int gap = (int) (6 * d);

        EditText etName = new EditText(requireContext());
        etName.setHint("Satuan (Dus)");
        etName.setText(name);
        etName.setMinHeight(minH);
        etName.setBackgroundResource(R.drawable.bg_dokan_input);
        etName.setPadding(hPad, 0, hPad, 0);
        etName.setTextSize(13f);
        LinearLayout.LayoutParams lpName = new LinearLayout.LayoutParams(0, minH, 1.2f);
        lpName.setMarginEnd(gap);
        etName.setLayoutParams(lpName);

        EditText etConv = new EditText(requireContext());
        etConv.setHint("Isi");
        etConv.setInputType(InputType.TYPE_CLASS_NUMBER);
        etConv.setText(conv);
        etConv.setMinHeight(minH);
        etConv.setBackgroundResource(R.drawable.bg_dokan_input);
        etConv.setPadding(hPad, 0, hPad, 0);
        etConv.setTextSize(13f);
        etConv.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams lpConv = new LinearLayout.LayoutParams(0, minH, 0.8f);
        lpConv.setMarginEnd(gap);
        etConv.setLayoutParams(lpConv);

        EditText etPrice = new EditText(requireContext());
        etPrice.setHint("Harga Rp");
        etPrice.setInputType(InputType.TYPE_CLASS_NUMBER);
        etPrice.setText(price);
        etPrice.setMinHeight(minH);
        etPrice.setBackgroundResource(R.drawable.bg_dokan_input);
        etPrice.setPadding(hPad, 0, hPad, 0);
        etPrice.setTextSize(13f);
        etPrice.setFontFeatureSettings("tnum");
        etPrice.setLayoutParams(new LinearLayout.LayoutParams(0, minH, 1.2f));

        rowLayout.addView(etName);
        rowLayout.addView(etConv);
        rowLayout.addView(etPrice);
        container.addView(rowLayout);
        rows.add(new ExtraUnitRow(unitId, etName, etConv, etPrice));
    }

    /** Modul 3: Daftar Kulakan (Menipis vs Semua) berbasis RecyclerView anti-ANR + Sticky Footer. */
    private void showKulakanSheet() {
        StoreEntity store = viewModel.getStoreValue();
        UserEntity user = viewModel.getUserValue();
        if (store == null || user == null) return;

        viewModel.runIo(() -> {
            List<ProductEntity> allActive = viewModel.getDatabase().productDao().getActiveProducts(store.storeId);
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null) return;
                openKulakanBottomSheet(store, user, allActive);
            });
        });
    }

    private void openKulakanBottomSheet(
            @NonNull StoreEntity store,
            @NonNull UserEntity user,
            @NonNull List<ProductEntity> allActive) {
        BottomSheetDialog sheet = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        trackSheet(sheet);
        View v = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_kulakan, null, false);
        sheet.setContentView(v);

        MaterialButton btnTabLow = v.findViewById(R.id.btnKulakanTabLow);
        MaterialButton btnTabAll = v.findViewById(R.id.btnKulakanTabAll);
        RecyclerView rvKulakan = v.findViewById(R.id.rvKulakanList);
        TextView tvKulakanEmpty = v.findViewById(R.id.tvKulakanEmpty);
        TextView tvCount = v.findViewById(R.id.tvKulakanSelectedCount);
        TextView tvTotalCap = v.findViewById(R.id.tvKulakanTotalCapital);
        MaterialButton btnRestock = v.findViewById(R.id.btnKulakanRestock);
        MaterialButton btnSendWa = v.findViewById(R.id.btnKulakanSendWa);

        Map<String, Boolean> checkedMap = new HashMap<>();
        Map<String, Integer> qtyMap = new HashMap<>();
        for (ProductEntity p : allActive) {
            boolean isLow = p.stockQty <= p.minStock;
            checkedMap.put(p.productId, isLow);
            qtyMap.put(p.productId, InventoryRepository.suggestKulakanQty(p));
        }

        final boolean[] showAllMode = {false};
        final boolean[] restocking = {false};

        Runnable recalcFooter = () -> {
            int count = 0;
            long totalCap = 0L;
            for (ProductEntity p : allActive) {
                if (Boolean.TRUE.equals(checkedMap.get(p.productId))) {
                    int q = qtyMap.getOrDefault(p.productId, 1);
                    if (q > 0) {
                        count++;
                        try {
                            totalCap = Math.addExact(totalCap, Math.multiplyExact((long) q, p.costPrice));
                        } catch (ArithmeticException ignored) {
                            totalCap = Long.MAX_VALUE;
                        }
                    }
                }
            }
            tvCount.setText("Total Estimasi Modal (" + count + " barang)");
            tvTotalCap.setText(CurrencyFormatter.formatRupiah(totalCap));
        };

        KulakanAdapter kulakanAdapter = new KulakanAdapter(checkedMap, qtyMap, recalcFooter::run);
        rvKulakan.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvKulakan.setAdapter(kulakanAdapter);

        Runnable renderList = () -> {
            List<ProductEntity> visible = new ArrayList<>();
            for (ProductEntity p : allActive) {
                if (showAllMode[0] || p.stockQty <= p.minStock) {
                    visible.add(p);
                }
            }
            kulakanAdapter.submitList(visible);
            if (tvKulakanEmpty != null) {
                tvKulakanEmpty.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
            }
            recalcFooter.run();
        };

        Runnable styleTabs = () -> {
            int activeBg = requireContext().getColor(R.color.dokan_primary);
            int activeFg = requireContext().getColor(R.color.dokan_on_primary);
            int inactiveFg = requireContext().getColor(R.color.dokan_muted_on_soft);
            if (!showAllMode[0]) {
                btnTabLow.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                btnTabLow.setTextColor(activeFg);
                btnTabAll.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                btnTabAll.setTextColor(inactiveFg);
            } else {
                btnTabAll.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                btnTabAll.setTextColor(activeFg);
                btnTabLow.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                btnTabLow.setTextColor(inactiveFg);
            }
        };

        btnTabLow.setOnClickListener(b -> { showAllMode[0] = false; styleTabs.run(); renderList.run(); });
        btnTabAll.setOnClickListener(b -> { showAllMode[0] = true; styleTabs.run(); renderList.run(); });

        btnSendWa.setOnClickListener(b -> {
            List<KulakanFormatter.KulakanOrderEntry> entries = new ArrayList<>();
            for (ProductEntity p : allActive) {
                if (Boolean.TRUE.equals(checkedMap.get(p.productId))) {
                    int q = qtyMap.getOrDefault(p.productId, 0);
                    if (q > 0) entries.add(new KulakanFormatter.KulakanOrderEntry(p, q));
                }
            }
            if (entries.isEmpty()) {
                Toast.makeText(requireContext(), "Pilih minimal 1 barang kulakan.", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                startActivity(KulakanFormatter.buildShareIntent(store.storeName, entries, LocalDate.now()));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(requireContext(), "Tidak ada aplikasi untuk mengirim daftar kulakan.", Toast.LENGTH_SHORT).show();
            }
        });

        btnRestock.setOnClickListener(b -> {
            if (restocking[0]) return;
            List<InventoryRepository.KulakanRestockItem> restockItems = new ArrayList<>();
            for (ProductEntity p : allActive) {
                if (Boolean.TRUE.equals(checkedMap.get(p.productId))) {
                    int q = qtyMap.getOrDefault(p.productId, 0);
                    if (q > 0) restockItems.add(new InventoryRepository.KulakanRestockItem(p.productId, q));
                }
            }
            if (restockItems.isEmpty()) {
                Toast.makeText(requireContext(), "Pilih minimal 1 barang untuk dicatat stok masuk.", Toast.LENGTH_SHORT).show();
                return;
            }
            restocking[0] = true;
            btnRestock.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    int count = viewModel.getInventoryRepo().recordBulkRestockFromKulakan(
                            store.storeId, restockItems, user.userId, user.role);
                    viewModel.notifyDataChanged();
                    mainHandler.post(() -> {
                        restocking[0] = false;
                        if (!isAdded() || getView() == null) return;
                        if (sheet.isShowing()) sheet.dismiss();
                        Toast.makeText(requireContext(), count + " barang berhasil di-restock massal!", Toast.LENGTH_LONG).show();
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        restocking[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnRestock.setEnabled(true);
                        Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });

        styleTabs.run();
        renderList.run();
        sheet.show();
    }

    /** Modul 3: Catat Stok Masuk / Retur BottomSheet dengan pratinjau delta real-time. */
    private void showStockMovementSheet(@NonNull ProductWithUnits item, boolean initialReturn) {
        BottomSheetDialog sheet = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        trackSheet(sheet);
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_stock_movement, null, false);
        sheet.setContentView(view);

        MaterialButton btnIn = view.findViewById(R.id.btnMoveModeIn);
        MaterialButton btnRet = view.findViewById(R.id.btnMoveModeReturn);
        TextView tvProd = view.findViewById(R.id.tvStockMoveProduct);
        ChipGroup chipUnits = view.findViewById(R.id.chipGroupStockUnits);
        TextInputEditText etQty = view.findViewById(R.id.etStockMoveQty);
        ChipGroup chipQtyPresets = view.findViewById(R.id.chipGroupStockQtyPresets);
        View panelReason = view.findViewById(R.id.panelReturnReason);
        ChipGroup chipReason = view.findViewById(R.id.chipGroupReturnReason);
        TextInputEditText etNote = view.findViewById(R.id.etStockMoveNote);
        TextView tvDeltaPreview = view.findViewById(R.id.tvStockDeltaPreview);
        MaterialButton btnSubmit = view.findViewById(R.id.btnStockMoveSubmit);

        tvProd.setText(item.product.name + " (" + item.getFormattedStockBreakdown() + ")");

        final boolean[] isReturn = {initialReturn};
        final ProductUnitEntity[] selectedUnit = new ProductUnitEntity[1];

        // Preset jumlah cepat (+5, +10, +20, atau +1 satuan grosir)
        int[] presetQtys = {1, 5, 10, 20};
        float density = getResources().getDisplayMetrics().density;
        float radius = getResources().getDimension(R.dimen.radius_input);
        for (int q : presetQtys) {
            Chip chip = new Chip(requireContext());
            chip.setId(View.generateViewId());
            chip.setText("+" + q);
            chip.setCheckable(false);
            chip.setEnsureMinTouchTargetSize(true);
            chip.setChipMinHeight(40f * density);
            chip.setShapeAppearanceModel(ShapeAppearanceModel.builder().setAllCornerSizes(radius).build());
            chip.setChipBackgroundColor(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_panel_soft)));
            chip.setChipStrokeColor(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_border)));
            chip.setChipStrokeWidth(density);
            chip.setTextColor(requireContext().getColor(R.color.dokan_text));
            chip.setFontFeatureSettings("tnum");
            chip.setOnClickListener(v -> etQty.setText(String.valueOf(q)));
            chipQtyPresets.addView(chip);
        }

        Runnable updateDelta = () -> {
            int qty = (int) parseLongOrZero(etQty);
            int conv = selectedUnit[0] != null ? selectedUnit[0].conversionQty : 1;
            int deltaBase = Math.max(0, qty) * conv;
            int oldStock = item.product.stockQty;
            int nextStock = isReturn[0] ? (oldStock - deltaBase) : (oldStock + deltaBase);
            String sign = isReturn[0] ? "-" : "+";
            tvDeltaPreview.setText("Pratinjau stok: " + oldStock + " " + item.product.baseUnit
                    + " (" + sign + deltaBase + ") → " + nextStock + " " + item.product.baseUnit);
            if (isReturn[0]) {
                tvDeltaPreview.setBackgroundResource(R.drawable.bg_badge_danger);
                tvDeltaPreview.setTextColor(requireContext().getColor(R.color.dokan_danger_on_bg));
            } else {
                tvDeltaPreview.setBackgroundResource(R.drawable.bg_badge_success);
                tvDeltaPreview.setTextColor(requireContext().getColor(R.color.dokan_success));
            }
        };

        Runnable syncModeUi = () -> {
            int primary = requireContext().getColor(R.color.dokan_primary);
            int onPrimary = requireContext().getColor(R.color.dokan_on_primary);
            int danger = requireContext().getColor(R.color.dokan_danger);
            int muted = requireContext().getColor(R.color.dokan_muted_on_soft);

            panelReason.setVisibility(isReturn[0] ? View.VISIBLE : View.GONE);
            if (isReturn[0]) {
                btnRet.setBackgroundTintList(ColorStateList.valueOf(danger));
                btnRet.setTextColor(onPrimary);
                btnIn.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                btnIn.setTextColor(muted);
                btnSubmit.setBackgroundTintList(ColorStateList.valueOf(danger));
                btnSubmit.setTextColor(onPrimary);
                btnSubmit.setText("Catat retur barang");
            } else {
                btnIn.setBackgroundTintList(ColorStateList.valueOf(primary));
                btnIn.setTextColor(onPrimary);
                btnRet.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                btnRet.setTextColor(muted);
                btnSubmit.setBackgroundTintList(ColorStateList.valueOf(primary));
                btnSubmit.setTextColor(onPrimary);
                btnSubmit.setText("Simpan stok masuk");
            }
            updateDelta.run();
        };

        for (int i = 0; i < item.units.size(); i++) {
            ProductUnitEntity u = item.units.get(i);
            Chip chip = KasaUiHelper.createFilterChip(
                    requireContext(), u.unitName + " (x" + u.conversionQty + ")", i == 0);
            chip.setOnClickListener(v -> {
                selectedUnit[0] = u;
                updateDelta.run();
            });
            chipUnits.addView(chip);
            if (i == 0) {
                selectedUnit[0] = u;
            }
        }

        etQty.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateDelta.run(); }
        });

        btnIn.setOnClickListener(v -> { isReturn[0] = false; syncModeUi.run(); });
        btnRet.setOnClickListener(v -> { isReturn[0] = true; syncModeUi.run(); });

        final boolean[] submittingMove = {false};
        btnSubmit.setOnClickListener(v -> {
            if (submittingMove[0]) return;
            StoreEntity store = viewModel.getStoreValue();
            UserEntity user = viewModel.getUserValue();
            if (store == null || user == null) return;
            ProductUnitEntity unit = selectedUnit[0];
            int conv = unit != null ? unit.conversionQty : 1;
            String uName = unit != null ? unit.unitName : item.product.baseUnit;
            int qty = (int) parseLongOrZero(etQty);
            String note = readText(etNote);

            InventoryRepository.ReturnReason reason = InventoryRepository.ReturnReason.DAMAGED;
            if (chipReason.getCheckedChipId() == R.id.chipReasonExpired) {
                reason = InventoryRepository.ReturnReason.EXPIRED;
            } else if (chipReason.getCheckedChipId() == R.id.chipReasonSupplier) {
                reason = InventoryRepository.ReturnReason.SUPPLIER;
            }
            final InventoryRepository.ReturnReason finalReason = reason;
            final boolean returning = isReturn[0];

            submittingMove[0] = true;
            btnSubmit.setEnabled(false);
            viewModel.runIo(() -> {
                try {
                    if (returning) {
                        viewModel.getInventoryRepo().recordStockReturn(
                                store.storeId, item.product.productId, qty, conv, uName,
                                finalReason, user.userId, user.role, note);
                    } else {
                        viewModel.getInventoryRepo().recordStockIn(
                                store.storeId, item.product.productId, qty, conv, uName,
                                user.userId, user.role, note);
                    }
                    viewModel.notifyDataChanged();
                    mainHandler.post(() -> {
                        submittingMove[0] = false;
                        if (!isAdded() || getView() == null) return;
                        if (sheet.isShowing()) sheet.dismiss();
                        Toast.makeText(requireContext(),
                                returning ? "Retur stok berhasil dicatat." : "Stok masuk berhasil dicatat.",
                                Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        submittingMove[0] = false;
                        if (!isAdded() || getView() == null) return;
                        btnSubmit.setEnabled(true);
                        Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });

        syncModeUi.run();
        sheet.show();
    }

    private void toggleArchive(@NonNull ProductWithUnits item) {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;
        boolean currentlyArchived = item.product.isArchived;

        Dialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(currentlyArchived ? "Pulihkan Barang?" : "Arsipkan Barang?")
                .setMessage(currentlyArchived
                        ? "Pulihkan \"" + item.product.name + "\" ke katalog aktif & indeks pencarian FTS4?"
                        : "Barang \"" + item.product.name + "\" akan disembunyikan dari kasir (soft-delete). Riwayat transaksi tetap aman & barcode dibebaskan.")
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(currentlyArchived ? "Pulihkan" : "Arsipkan", (d, w) -> viewModel.runIo(() -> {
                    try {
                        if (currentlyArchived) {
                            viewModel.getInventoryRepo().restoreProduct(store.storeId, item.product.productId);
                        } else {
                            viewModel.getInventoryRepo().archiveProduct(store.storeId, item.product.productId);
                        }
                        viewModel.notifyDataChanged();
                        mainHandler.post(() -> {
                            if (!isAdded() || getView() == null) return;
                            Toast.makeText(requireContext(),
                                    currentlyArchived ? "Barang berhasil dipulihkan." : "Barang diarsipkan.",
                                    Toast.LENGTH_SHORT).show();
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

    @Override
    public void onDestroyView() {
        scanner.dismiss();
        super.onDestroyView();
        mainHandler.removeCallbacks(searchDebounceRunnable);
        if (activeDialog != null && activeDialog.isShowing()) activeDialog.dismiss();
        if (activeSheet != null && activeSheet.isShowing()) activeSheet.dismiss();
        activeDialog = null;
        activeSheet = null;
    }

    @NonNull
    private static String readText(@Nullable TextInputEditText et) {
        return et != null && et.getText() != null ? et.getText().toString().trim() : "";
    }

    private static long parseLongOrZero(@Nullable TextInputEditText et) {
        return parseRawLong(readText(et));
    }

    private static long importAmount(String raw) {
        Long amount = CurrencyFormatter.parseRupiah(raw);
        if (amount == null || amount < 0) throw new IllegalArgumentException("Angka tidak valid.");
        return amount;
    }

    private static long parseRawLong(@NonNull String raw) {
        Long val = CurrencyFormatter.parseRupiah(raw);
        return val == null ? 0L : val;
    }

    private static final class ExtraUnitRow {
        @Nullable final String unitId;
        final EditText etUnitName;
        final EditText etConv;
        final EditText etPrice;

        ExtraUnitRow(@Nullable String unitId, EditText etUnitName, EditText etConv, EditText etPrice) {
            this.unitId = unitId;
            this.etUnitName = etUnitName;
            this.etConv = etConv;
            this.etPrice = etPrice;
        }
    }
}
