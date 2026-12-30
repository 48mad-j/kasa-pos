package com.nata.pos.demo.ui.kasir;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;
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
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StockPriceLogEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.data.repository.CheckoutRepository;
import com.nata.pos.core.domain.AppTab;
import com.nata.pos.core.domain.CartItem;
import com.nata.pos.core.domain.CartMutationResult;
import com.nata.pos.core.domain.CartState;
import com.nata.pos.core.service.ReceiptFormatter;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.MainActivity;
import com.nata.pos.demo.PosAppViewModel;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.BarcodeSheet;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;
import com.nata.pos.demo.ui.common.ProductFormDialogHelper;
import com.nata.pos.demo.ui.common.ReceiptPrinter;
import com.nata.pos.demo.ui.common.StoreMediaHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Modul 2 Kasir Terpadu KASA POS:
 * - Satu katalog, satu keranjang, satu alur transaksi untuk semua jenis usaha
 * - Pengalih Daftar / Grid Foto Multi-Satuan / Mode Pemindai (tersimpan per toko)
 * - Keranjang, diskon, metode bayar, pencarian, dan kategori tetap utuh saat berpindah mode atau rotasi
 */
public class KasirFragment extends Fragment {
    private static final String CATEGORY_ALL = "Semua";
    private static final String PREF_KEY_VIEW_MODE_PREFIX = "kasir_view_mode_";
    private static final String STATE_SEARCH_QUERY = "state_kasir_search";
    private static final String STATE_CATEGORY = "state_kasir_category";
    private static final String STATE_METHOD = "state_kasir_method";
    private static final String STATE_VIEW_MODE = "state_kasir_view_mode";
    private static final String STATE_SCANNER_SELECTED_KEY = "state_scanner_selected_key";

    private enum CatalogViewMode {
        LIST,
        GRID,
        SCANNER
    }

    private PosAppViewModel viewModel;
    private final ReceiptPrinter printer = new ReceiptPrinter(this);

    private View panelSearchRow;
    private View panelScannerBar;
    private EditText etSearch;
    private EditText etScannerInput;
    private TextView tvScannerModeFeedback;
    private RecyclerView rvScannerSuggestions;
    private View scrollCategories;
    private LinearLayout containerCategoryTabs;
    private ImageButton btnViewModeList;
    private ImageButton btnViewModeGrid;
    private ImageButton btnViewModeScanner;

    @Nullable private MaterialButton btnModeTunai;
    @Nullable private MaterialButton btnModeKasbon;
    private View panelQuickRail;
    private LinearLayout containerQuickRail;
    private RecyclerView rvProducts;
    private View panelScannerTable;
    private RecyclerView rvScannerCartTable;
    private View panelScannerEmpty;
    private View panelScannerActions;
    private MaterialButton btnScannerEditQty;
    private MaterialButton btnScannerRemoveItem;
    private View progressLoading;
    private View panelEmpty;
    private TextView tvEmpty;
    private MaterialButton btnEmptyAction;

    private KasirProductAdapter productAdapter;
    private ScannerCartAdapter scannerCartAdapter;
    private ScannerSuggestionAdapter scannerSuggestionAdapter;

    // Sticky Cart Bar Ponsel
    @Nullable private View stickyCartBar;
    @Nullable private TextView tvStickyCartCount;
    @Nullable private TextView tvStickyCartTotal;
    @Nullable private TextView btnOpenCartSheet;

    // Panel Checkout (Tablet kanan / BottomSheet Ponsel)
    @Nullable private CartPanelHolder tabletCartHolder;
    @Nullable private CartPanelHolder sheetCartHolder;
    @Nullable private BottomSheetDialog activeCartSheet;
    @Nullable private BottomSheetDialog activeMoreUnitsSheet;
    @Nullable private BottomSheetDialog activeReceiptSheet;
    @Nullable private Dialog activeQtyDialog;
    @Nullable private Dialog activeQuickAddDialog;
    @Nullable private ProductFormDialogHelper.PhotoPickCallback pendingPhotoPickCallback;
    private final BarcodeSheet scanner = new BarcodeSheet(this);
    private final ActivityResultLauncher<String[]> pickProductPhotoLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null && pendingPhotoPickCallback != null && isAdded()) {
                    pendingPhotoPickCallback.onPhotoPicked(uri);
                }
            });
    private final ProductFormDialogHelper.PhotoPickerBridge photoPickerBridge =
            new ProductFormDialogHelper.PhotoPickerBridge() {
                @Override
                public void requestPickPhoto(@NonNull ProductFormDialogHelper.PhotoPickCallback callback) {
                    pendingPhotoPickCallback = callback;
                    try {
                        pickProductPhotoLauncher.launch(new String[]{"image/*"});
                    } catch (ActivityNotFoundException e) {
                        pendingPhotoPickCallback = null;
                        if (isAdded()) {
                            Toast.makeText(requireContext(),
                                    "Perangkat tidak memiliki aplikasi pemilih gambar.", Toast.LENGTH_SHORT).show();
                        }
                    }
                }

                @Override
                public void clearPendingPhotoCallback() {
                    pendingPhotoPickCallback = null;
                }
            };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicLong loadProductsSeq = new AtomicLong(0L);
    private final AtomicLong scannerSearchSeq = new AtomicLong(0L);
    private final Runnable searchDebounceRunnable = this::loadProducts;
    private final Runnable scannerSuggestDebounceRunnable = this::loadScannerSuggestions;
    private int lastObservedDataVersion = -1;

    private CatalogViewMode viewMode = CatalogViewMode.LIST;
    private int currentGridSpan = 2;
    private String defaultCheckoutMethod = PosConstants.PaymentMethod.TUNAI;
    private String currentSearchQuery = "";
    private String scannerQuery = "";
    @Nullable private String selectedScannerKey = null;
    @Nullable private List<ProductWithUnits> catalog;
    private String selectedCategory = CATEGORY_ALL;
    private List<String> lastCategories = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_kasir, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(PosAppViewModel.class);

        if (savedInstanceState != null) {
            currentSearchQuery = savedInstanceState.getString(STATE_SEARCH_QUERY, "");
            selectedCategory = savedInstanceState.getString(STATE_CATEGORY, CATEGORY_ALL);
            defaultCheckoutMethod = savedInstanceState.getString(STATE_METHOD, PosConstants.PaymentMethod.TUNAI);
            selectedScannerKey = savedInstanceState.getString(STATE_SCANNER_SELECTED_KEY, null);
            String savedMode = savedInstanceState.getString(STATE_VIEW_MODE, null);
            viewMode = parseViewMode(savedMode);
        } else {
            viewMode = loadSavedViewMode();
        }

        panelSearchRow = view.findViewById(R.id.panelKasirSearchRow);
        panelScannerBar = view.findViewById(R.id.panelKasirScannerBar);
        etSearch = view.findViewById(R.id.etKasirSearch);
        etScannerInput = view.findViewById(R.id.etKasirScannerInput);
        tvScannerModeFeedback = view.findViewById(R.id.tvScannerModeFeedback);
        rvScannerSuggestions = view.findViewById(R.id.rvScannerSuggestions);
        scrollCategories = view.findViewById(R.id.scrollKasirCategories);
        containerCategoryTabs = view.findViewById(R.id.containerKasirCategoryTabs);
        btnViewModeList = view.findViewById(R.id.btnViewModeList);
        btnViewModeGrid = view.findViewById(R.id.btnViewModeGrid);
        btnViewModeScanner = view.findViewById(R.id.btnViewModeScanner);

        btnModeTunai = view.findViewById(R.id.btnKasirModeTunai);
        btnModeKasbon = view.findViewById(R.id.btnKasirModeKasbon);
        panelQuickRail = view.findViewById(R.id.panelKasirQuickRail);
        containerQuickRail = view.findViewById(R.id.containerKasirQuickRail);
        rvProducts = view.findViewById(R.id.rvKasirProducts);
        panelScannerTable = view.findViewById(R.id.panelKasirScannerTable);
        rvScannerCartTable = view.findViewById(R.id.rvScannerCartTable);
        panelScannerEmpty = view.findViewById(R.id.panelScannerEmpty);
        panelScannerActions = view.findViewById(R.id.panelScannerActions);
        btnScannerEditQty = view.findViewById(R.id.btnScannerEditQty);
        btnScannerRemoveItem = view.findViewById(R.id.btnScannerRemoveItem);
        progressLoading = view.findViewById(R.id.progressKasirLoading);
        panelEmpty = view.findViewById(R.id.panelKasirEmpty);
        tvEmpty = view.findViewById(R.id.tvKasirEmpty);
        btnEmptyAction = view.findViewById(R.id.btnKasirEmptyAction);

        if (btnModeTunai != null) {
            btnModeTunai.setOnClickListener(v -> setKasirQuickMode(PosConstants.PaymentMethod.TUNAI));
        }
        if (btnModeKasbon != null) {
            btnModeKasbon.setOnClickListener(v -> setKasirQuickMode(PosConstants.PaymentMethod.KASBON));
        }

        btnViewModeList.setOnClickListener(v -> setCatalogViewMode(CatalogViewMode.LIST));
        btnViewModeGrid.setOnClickListener(v -> setCatalogViewMode(CatalogViewMode.GRID));
        btnViewModeScanner.setOnClickListener(v -> setCatalogViewMode(CatalogViewMode.SCANNER));

        productAdapter = new KasirProductAdapter(new KasirProductAdapter.Listener() {
            @Override
            public void onUnitAddClicked(@NonNull ProductWithUnits product, @NonNull ProductUnitEntity unit) {
                addUnitToCart(product.product, unit);
            }

            @Override
            public void onInlineDelta(
                    @NonNull ProductWithUnits product,
                    @NonNull CartItem cartItem,
                    int nextQty) {
                CartMutationResult res = viewModel.updateCartQty(cartItem.getKey(), nextQty);
                if (!res.success && res.errorMessage != null) {
                    Toast.makeText(requireContext(), res.errorMessage, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onMoreUnitsClicked(@NonNull ProductWithUnits product) {
                showMoreUnitsBottomSheet(product);
            }
        });
        rvProducts.setAdapter(productAdapter);
        rvProducts.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (viewMode == CatalogViewMode.GRID && (r - l) != (or - ol)) {
                updateGridLayoutManagerForWidth(r - l);
            }
        });

        scannerCartAdapter = new ScannerCartAdapter(item -> {
            selectedScannerKey = item.getKey();
            renderScannerTable(viewModel.getCartValue());
        });
        rvScannerCartTable.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvScannerCartTable.setAdapter(scannerCartAdapter);

        scannerSuggestionAdapter = new ScannerSuggestionAdapter(pw -> {
            ProductUnitEntity base = pw.getBaseUnitEntry();
            if (base == null) return;
            CartMutationResult res = viewModel.addToCart(pw.product, base, 1);
            if (res.success && res.item != null) {
                selectedScannerKey = res.item.getKey();
                showScannerFeedback("Ditambahkan: +1 " + pw.product.name + " (" + base.unitName + ")");
                etScannerInput.setText("");
                rvScannerSuggestions.setVisibility(View.GONE);
            } else if (res.errorMessage != null) {
                showScannerFeedback(res.errorMessage);
            }
        });
        rvScannerSuggestions.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvScannerSuggestions.setAdapter(scannerSuggestionAdapter);

        if (!currentSearchQuery.isEmpty()) {
            etSearch.setText(currentSearchQuery);
        }
        etSearch.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                currentSearchQuery = s != null ? s.toString().trim() : "";
                mainHandler.removeCallbacks(searchDebounceRunnable);
                mainHandler.postDelayed(searchDebounceRunnable, 160L);
            }
        });
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH && !currentSearchQuery.isEmpty()) {
                tryBarcodeScan(currentSearchQuery, true, null);
                return true;
            }
            return false;
        });

        etScannerInput.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                scannerQuery = s != null ? s.toString().trim() : "";
                mainHandler.removeCallbacks(scannerSuggestDebounceRunnable);
                if (scannerQuery.isEmpty()) {
                    rvScannerSuggestions.setVisibility(View.GONE);
                } else {
                    mainHandler.postDelayed(scannerSuggestDebounceRunnable, 140L);
                }
            }
        });
        etScannerInput.setOnEditorActionListener((v, actionId, event) -> {
            boolean isSubmit = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                            && event.getAction() == KeyEvent.ACTION_DOWN);
            if (isSubmit && !scannerQuery.isEmpty()) {
                String code = scannerQuery;
                tryBarcodeScan(code, false, (msg, added) -> {
                    showScannerFeedback(msg);
                    if (added) {
                        etScannerInput.setText("");
                        rvScannerSuggestions.setVisibility(View.GONE);
                    }
                });
                return true;
            }
            return false;
        });

        view.findViewById(R.id.btnKasirBarcodeQuick).setOnClickListener(v -> showBarcodeScannerDialog());
        view.findViewById(R.id.btnKasirScannerCamera).setOnClickListener(v -> showBarcodeScannerDialog());
        view.findViewById(R.id.btnScannerEmptyOpenCamera).setOnClickListener(v -> showBarcodeScannerDialog());
        btnScannerEditQty.setOnClickListener(v -> openScannerEditQtyDialog());
        btnScannerRemoveItem.setOnClickListener(v -> removeSelectedScannerItem());

        View tabletPane = view.findViewById(R.id.tabletCartPane);
        if (tabletPane != null) {
            tabletCartHolder = new CartPanelHolder(tabletPane, null, false, defaultCheckoutMethod);
        } else {
            stickyCartBar = view.findViewById(R.id.stickyCartBar);
            tvStickyCartCount = view.findViewById(R.id.tvStickyCartCount);
            tvStickyCartTotal = view.findViewById(R.id.tvStickyCartTotal);
            btnOpenCartSheet = view.findViewById(R.id.btnOpenCartSheet);
            View btnReview = view.findViewById(R.id.btnOpenCartReview);
            View btnPayContainer = view.findViewById(R.id.btnOpenCartSheetContainer);
            if (btnReview != null) btnReview.setOnClickListener(v -> openPhoneCartBottomSheet(false));
            if (btnPayContainer != null) btnPayContainer.setOnClickListener(v -> openPhoneCartBottomSheet(true));
            else if (btnOpenCartSheet != null) btnOpenCartSheet.setOnClickListener(v -> openPhoneCartBottomSheet(true));
        }

        renderKasirModeToggle();
        applyCatalogViewModeUi();

        Integer initVer = viewModel.getDataVersion().getValue();
        lastObservedDataVersion = initVer != null ? initVer : 0;
        viewModel.getCartState().observe(getViewLifecycleOwner(), this::renderCartState);
        viewModel.getDataVersion().observe(getViewLifecycleOwner(), v -> {
            int ver = v != null ? v : 0;
            if (ver == lastObservedDataVersion) return;
            lastObservedDataVersion = ver;
            catalog = null;
            loadProducts();
        });

        loadProducts();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SEARCH_QUERY, currentSearchQuery);
        outState.putString(STATE_CATEGORY, selectedCategory);
        outState.putString(STATE_METHOD, defaultCheckoutMethod);
        outState.putString(STATE_VIEW_MODE, viewMode.name());
        outState.putString(STATE_SCANNER_SELECTED_KEY, selectedScannerKey);
    }

    @NonNull
    private CatalogViewMode loadSavedViewMode() {
        StoreEntity store = viewModel.getStoreValue();
        String key = PREF_KEY_VIEW_MODE_PREFIX + (store != null ? store.storeId : "default");
        SharedPreferences prefs = requireContext().getSharedPreferences(MainActivity.PREFS_UI, Context.MODE_PRIVATE);
        return parseViewMode(prefs.getString(key, CatalogViewMode.LIST.name()));
    }

    private void saveViewModePreference(@NonNull CatalogViewMode mode) {
        StoreEntity store = viewModel.getStoreValue();
        String key = PREF_KEY_VIEW_MODE_PREFIX + (store != null ? store.storeId : "default");
        requireContext().getSharedPreferences(MainActivity.PREFS_UI, Context.MODE_PRIVATE)
                .edit()
                .putString(key, mode.name())
                .apply();
    }

    @NonNull
    private static CatalogViewMode parseViewMode(@Nullable String raw) {
        if (CatalogViewMode.GRID.name().equals(raw)) return CatalogViewMode.GRID;
        if (CatalogViewMode.SCANNER.name().equals(raw)) return CatalogViewMode.SCANNER;
        return CatalogViewMode.LIST;
    }

    private void setCatalogViewMode(@NonNull CatalogViewMode next) {
        if (viewMode == next) return;
        viewMode = next;
        saveViewModePreference(next);
        applyCatalogViewModeUi();
        renderCartState(viewModel.getCartValue());
        if (next != CatalogViewMode.SCANNER) {
            loadProducts();
        }
    }

    private void applyCatalogViewModeUi() {
        boolean isList = viewMode == CatalogViewMode.LIST;
        boolean isGrid = viewMode == CatalogViewMode.GRID;
        boolean isScanner = viewMode == CatalogViewMode.SCANNER;

        panelSearchRow.setVisibility(isScanner ? View.GONE : View.VISIBLE);
        panelScannerBar.setVisibility(isScanner ? View.VISIBLE : View.GONE);
        scrollCategories.setVisibility(isScanner ? View.INVISIBLE : View.VISIBLE);
        rvProducts.setVisibility(isScanner ? View.GONE : View.VISIBLE);
        panelScannerTable.setVisibility(isScanner ? View.VISIBLE : View.GONE);
        if (isScanner) {
            panelQuickRail.setVisibility(View.GONE);
            panelEmpty.setVisibility(View.GONE);
        }

        styleModeButton(btnViewModeList, isList);
        styleModeButton(btnViewModeGrid, isGrid);
        styleModeButton(btnViewModeScanner, isScanner);

        productAdapter.setGridMode(isGrid);
        if (isGrid) {
            int measuredW = rvProducts.getWidth();
            if (measuredW > 0) {
                updateGridLayoutManagerForWidth(measuredW);
            } else {
                int fallbackSpan = MainActivity.isTabletDevice(requireContext()) ? 3 : 2;
                currentGridSpan = fallbackSpan;
                rvProducts.setLayoutManager(new GridLayoutManager(requireContext(), fallbackSpan));
                rvProducts.post(() -> {
                    if (isAdded() && viewMode == CatalogViewMode.GRID && rvProducts.getWidth() > 0) {
                        updateGridLayoutManagerForWidth(rvProducts.getWidth());
                    }
                });
            }
        } else if (isList) {
            rvProducts.setLayoutManager(new LinearLayoutManager(requireContext()));
        }
    }

    private void updateGridLayoutManagerForWidth(int widthPx) {
        if (!isAdded() || widthPx <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        float fontScale = getResources().getConfiguration().fontScale;
        float widthDp = widthPx / d;
        boolean isTablet = MainActivity.isTabletDevice(requireContext());

        int span;
        if (isTablet) {
            if (widthDp >= 470f && fontScale <= 1.15f) span = 3;
            else if (widthDp >= 290f) span = 2;
            else span = 1;
        } else {
            span = (widthDp < 310f && fontScale > 1.08f) ? 1 : 2;
        }
        float cardWidthDp = widthDp / span;
        productAdapter.setCompactGridColumns(cardWidthDp < 168f);

        RecyclerView.LayoutManager lm = rvProducts.getLayoutManager();
        if (!(lm instanceof GridLayoutManager) || ((GridLayoutManager) lm).getSpanCount() != span) {
            currentGridSpan = span;
            rvProducts.setLayoutManager(new GridLayoutManager(requireContext(), span));
        }
    }

    private void styleModeButton(@NonNull ImageButton btn, boolean active) {
        if (active) {
            btn.setBackgroundResource(R.drawable.bg_kasa_stepper_pill);
            btn.setImageTintList(ColorStateList.valueOf(requireContext().getColor(R.color.kasa_accent)));
        } else {
            btn.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            btn.setImageTintList(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_muted)));
        }
    }

    private void showScannerFeedback(@NonNull String message) {
        if (tvScannerModeFeedback == null) return;
        tvScannerModeFeedback.setText(message);
        tvScannerModeFeedback.setVisibility(View.VISIBLE);
        boolean isError = message.contains("tidak ditemukan") || message.contains("habis") || message.contains("tidak mencukupi");
        tvScannerModeFeedback.setBackgroundResource(isError ? R.drawable.bg_badge_danger : R.drawable.bg_badge_primary_soft);
        tvScannerModeFeedback.setTextColor(requireContext().getColor(
                isError ? R.color.dokan_danger_on_bg : R.color.dokan_primary_on_soft));
    }

    private void loadScannerSuggestions() {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null || scannerQuery.isEmpty() || viewMode != CatalogViewMode.SCANNER) return;
        final long seq = scannerSearchSeq.incrementAndGet();
        final String q = scannerQuery;
        viewModel.runIo(() -> {
            List<ProductWithUnits> matches = viewModel.getDatabase().productDao()
                    .searchProductsWithUnitsFts(store.storeId, q, 6);
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null || seq != scannerSearchSeq.get() || viewMode != CatalogViewMode.SCANNER) {
                    return;
                }
                if (matches.isEmpty()) {
                    rvScannerSuggestions.setVisibility(View.GONE);
                } else {
                    scannerSuggestionAdapter.submitList(matches);
                    rvScannerSuggestions.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void setKasirQuickMode(@NonNull String paymentMethod) {
        defaultCheckoutMethod = paymentMethod;
        renderKasirModeToggle();
        if (tabletCartHolder != null) {
            tabletCartHolder.selectMethod(paymentMethod);
        }
        if (sheetCartHolder != null) {
            sheetCartHolder.selectMethod(paymentMethod);
        }
    }

    private void renderKasirModeToggle() {
        boolean isKasbon = PosConstants.PaymentMethod.KASBON.equals(defaultCheckoutMethod);
        if (btnModeTunai != null && btnModeKasbon != null) {
            int activeBg = requireContext().getColor(R.color.dokan_primary);
            int activeFg = requireContext().getColor(R.color.dokan_on_primary);
            int inactiveBg = requireContext().getColor(R.color.dokan_panel);
            int inactiveFg = requireContext().getColor(R.color.dokan_muted);
            if (isKasbon) {
                btnModeKasbon.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                btnModeKasbon.setTextColor(activeFg);
                btnModeTunai.setBackgroundTintList(ColorStateList.valueOf(inactiveBg));
                btnModeTunai.setTextColor(inactiveFg);
            } else {
                btnModeTunai.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                btnModeTunai.setTextColor(activeFg);
                btnModeKasbon.setBackgroundTintList(ColorStateList.valueOf(inactiveBg));
                btnModeKasbon.setTextColor(inactiveFg);
            }
        }
        if (btnOpenCartSheet != null) {
            btnOpenCartSheet.setText(isKasbon ? "Kasbon" : getString(R.string.kasir_btn_pay));
        }
    }

    private void loadProducts() {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;
        final long seq = loadProductsSeq.incrementAndGet();
        final String query = currentSearchQuery;
        final String cat = selectedCategory;
        List<ProductWithUnits> cached = catalog;
        if (progressLoading != null && productAdapter.getItemCount() == 0 && viewMode != CatalogViewMode.SCANNER) {
            progressLoading.setVisibility(View.VISIBLE);
        }

        viewModel.runIo(() -> {
            List<ProductWithUnits> allActive = cached != null ? cached
                    : viewModel.getDatabase().productDao().activeCatalog(store.storeId);

            List<StockPriceLogEntity> recentSales = query.isEmpty()
                    ? viewModel.getDatabase().stockLogDao().getRecentByAction(store.storeId, PosConstants.StockActionType.SALE, 60)
                    : java.util.Collections.emptyList();
            Map<String, Integer> saleFreq = new HashMap<>();
            for (StockPriceLogEntity log : recentSales) {
                if (log.productId != null) {
                    int prev = saleFreq.getOrDefault(log.productId, 0);
                    saleFreq.put(log.productId, prev + Math.max(1, Math.abs(log.stockDelta)));
                }
            }
            List<ProductWithUnits> quickTop = new ArrayList<>();
            for (ProductWithUnits pw : allActive) {
                if (query.isEmpty() && saleFreq.containsKey(pw.product.productId)
                        && pw.product.stockQty > 0 && pw.getBaseUnitEntry() != null) {
                    quickTop.add(pw);
                }
            }
            quickTop.sort((a, b) -> Integer.compare(
                    saleFreq.getOrDefault(b.product.productId, 0),
                    saleFreq.getOrDefault(a.product.productId, 0)));
            if (quickTop.size() > 4) {
                quickTop = new ArrayList<>(quickTop.subList(0, 4));
            }

            Set<String> categories = new LinkedHashSet<>();
            categories.add(CATEGORY_ALL);
            for (ProductWithUnits pw : allActive) {
                if (!pw.product.category.trim().isEmpty()) {
                    categories.add(pw.product.category.trim());
                }
            }
            List<String> catList = new ArrayList<>(categories);

            String effectiveCat = cat;
            boolean catStillExists = CATEGORY_ALL.equals(cat);
            if (!catStillExists) {
                for (String c : catList) {
                    if (c.equalsIgnoreCase(cat)) {
                        catStillExists = true;
                        break;
                    }
                }
                if (!catStillExists) {
                    effectiveCat = CATEGORY_ALL;
                }
            }

            List<ProductWithUnits> queried = query.isEmpty()
                    ? allActive
                    : viewModel.getDatabase().productDao().searchProductsWithUnitsFts(store.storeId, query, -1);

            List<ProductWithUnits> filtered = new ArrayList<>();
            for (ProductWithUnits pw : queried) {
                if (query.isEmpty() && pw.product.stockQty <= 0) {
                    continue;
                }
                if (!CATEGORY_ALL.equals(effectiveCat) && !effectiveCat.equalsIgnoreCase(pw.product.category)) {
                    continue;
                }
                filtered.add(pw);
            }

            final String finalCat = effectiveCat;
            final boolean categoryReset = !finalCat.equals(cat);
            final List<ProductWithUnits> finalQuickTop = quickTop;
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null || seq != loadProductsSeq.get()) return;
                if (progressLoading != null) progressLoading.setVisibility(View.GONE);
                if (categoryReset) {
                    selectedCategory = finalCat;
                }
                if (!catList.equals(lastCategories) || categoryReset || containerCategoryTabs.getChildCount() == 0) {
                    lastCategories = catList;
                    renderCategoryTabs(catList);
                }
                if (viewMode != CatalogViewMode.SCANNER) {
                    renderQuickRail(CATEGORY_ALL.equals(finalCat) ? finalQuickTop : new ArrayList<>());
                } else {
                    panelQuickRail.setVisibility(View.GONE);
                }

                catalog = allActive;
                if (cached == null && viewModel.reconcileCartWithCatalog(allActive) > 0) {
                    Toast.makeText(requireContext(),
                            "Keranjang diselaraskan dengan pembaruan stok dan harga terbaru.",
                            Toast.LENGTH_SHORT).show();
                }
                productAdapter.submitList(filtered);
                productAdapter.updateCartState(viewModel.getCartValue());

                boolean isEmpty = filtered.isEmpty() && viewMode != CatalogViewMode.SCANNER;
                panelEmpty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
                if (isEmpty) {
                    boolean isFiltered = !query.isEmpty() || !CATEGORY_ALL.equals(selectedCategory);
                    if (!query.isEmpty()) {
                        tvEmpty.setText("Tidak ditemukan produk untuk \"" + query + "\".");
                    } else if (!CATEGORY_ALL.equals(selectedCategory)) {
                        tvEmpty.setText("Belum ada produk berstok aktif di kategori \"" + selectedCategory + "\".");
                    } else {
                        tvEmpty.setText("Belum ada produk berstok aktif. Tambahkan barang di tab Barang.");
                    }
                    if (btnEmptyAction != null) {
                        if (isFiltered) {
                            btnEmptyAction.setText("Reset pencarian & filter");
                            btnEmptyAction.setOnClickListener(v -> {
                                selectedCategory = CATEGORY_ALL;
                                if (etSearch != null && !currentSearchQuery.isEmpty()) {
                                    etSearch.setText("");
                                } else {
                                    loadProducts();
                                }
                            });
                        } else {
                            btnEmptyAction.setText("Buka Tab Barang");
                            btnEmptyAction.setOnClickListener(v -> viewModel.selectTab(AppTab.BARANG));
                        }
                    }
                }
            });
        });
    }

    /** Tab kategori horizontal bergaya Tabetei dengan garis bawah jingga aktif. */
    private void renderCategoryTabs(@NonNull List<String> categories) {
        containerCategoryTabs.removeAllViews();
        Context ctx = requireContext();
        float d = getResources().getDisplayMetrics().density;
        Typeface fontBold = ResourcesCompat.getFont(ctx, R.font.open_sans_bold);
        Typeface fontSemi = ResourcesCompat.getFont(ctx, R.font.open_sans_semibold);

        for (int i = 0; i < categories.size(); i++) {
            String cat = categories.get(i);
            boolean active = cat.equalsIgnoreCase(selectedCategory);

            LinearLayout tab = new LinearLayout(ctx);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER_HORIZONTAL);
            tab.setMinimumHeight((int) (46 * d));
            tab.setClickable(true);
            tab.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart((int) (18 * d));
            tab.setLayoutParams(lp);

            TextView tv = new TextView(ctx);
            tv.setText(cat);
            tv.setTextSize(14f);
            tv.setTypeface(active ? fontBold : fontSemi);
            tv.setTextColor(ctx.getColor(active ? R.color.dokan_primary : R.color.dokan_muted));
            tv.setPadding((int) (2 * d), (int) (12 * d), (int) (2 * d), (int) (10 * d));

            View indicator = new View(ctx);
            LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) (2.5f * d));
            indicator.setLayoutParams(indLp);
            if (active) {
                GradientDrawable bar = new GradientDrawable();
                bar.setCornerRadius(2f * d);
                bar.setColor(ctx.getColor(R.color.kasa_accent));
                indicator.setBackground(bar);
            } else {
                indicator.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            }

            tab.addView(tv);
            tab.addView(indicator);
            tab.setOnClickListener(v -> {
                selectedCategory = cat;
                renderCategoryTabs(lastCategories);
                loadProducts();
            });
            containerCategoryTabs.addView(tab);
        }
    }

    private void renderQuickRail(@NonNull List<ProductWithUnits> items) {
        if (panelQuickRail == null || containerQuickRail == null) return;
        if (items.isEmpty()) {
            panelQuickRail.setVisibility(View.GONE);
            return;
        }
        panelQuickRail.setVisibility(View.VISIBLE);
        containerQuickRail.removeAllViews();
        float d = getResources().getDisplayMetrics().density;

        for (int i = 0; i < items.size(); i++) {
            ProductWithUnits pw = items.get(i);
            ProductUnitEntity base = pw.getBaseUnitEntry();
            if (base == null) continue;

            MaterialCardView tile = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    (int) (144 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart((int) (8 * d));
            tile.setLayoutParams(lp);
            tile.setMinimumHeight((int) (54 * d));
            tile.setRadius(10f * d);
            tile.setCardElevation(0f);
            tile.setCardBackgroundColor(requireContext().getColor(R.color.dokan_panel));
            tile.setStrokeWidth((int) d);
            tile.setStrokeColor(requireContext().getColor(R.color.dokan_border));
            tile.setClickable(true);
            tile.setFocusable(true);
            tile.setContentDescription("Tambah cepat " + pw.product.name);

            LinearLayout inner = new LinearLayout(requireContext());
            inner.setOrientation(LinearLayout.VERTICAL);
            int pad = (int) (10 * d);
            inner.setPadding(pad, (int) (7 * d), pad, (int) (7 * d));

            TextView tvName = new TextView(requireContext());
            tvName.setText(pw.product.name);
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setTextSize(12f);
            tvName.setTypeface(null, Typeface.BOLD);
            tvName.setTextColor(requireContext().getColor(R.color.dokan_text));

            LinearLayout foot = new LinearLayout(requireContext());
            foot.setOrientation(LinearLayout.HORIZONTAL);
            foot.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams footLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            footLp.topMargin = (int) (4 * d);
            foot.setLayoutParams(footLp);

            TextView tvPrice = new TextView(requireContext());
            tvPrice.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tvPrice.setText(CurrencyFormatter.formatRupiah(base.unitPrice));
            tvPrice.setTextSize(12f);
            tvPrice.setFontFeatureSettings("tnum");
            tvPrice.setTypeface(null, Typeface.BOLD);
            tvPrice.setTextColor(requireContext().getColor(R.color.dokan_text));

            TextView tvPlus = new TextView(requireContext());
            tvPlus.setLayoutParams(new LinearLayout.LayoutParams((int) (24 * d), (int) (24 * d)));
            tvPlus.setGravity(Gravity.CENTER);
            tvPlus.setBackgroundResource(R.drawable.bg_kasa_stepper_pill);
            tvPlus.setText("+");
            tvPlus.setTextSize(14f);
            tvPlus.setTypeface(null, Typeface.BOLD);
            tvPlus.setTextColor(requireContext().getColor(R.color.kasa_accent));

            foot.addView(tvPrice);
            foot.addView(tvPlus);
            inner.addView(tvName);
            inner.addView(foot);
            tile.addView(inner);

            tile.setOnClickListener(v -> addUnitToCart(pw.product, base));
            containerQuickRail.addView(tile);
        }
    }

    /** Bottom sheet pemilihan satuan tambahan untuk produk yang memiliki > 2 satuan jual. */
    private void showMoreUnitsBottomSheet(@NonNull ProductWithUnits item) {
        if (!isAdded()) return;
        if (activeMoreUnitsSheet != null && activeMoreUnitsSheet.isShowing()) {
            activeMoreUnitsSheet.dismiss();
        }
        Context ctx = requireContext();
        float d = getResources().getDisplayMetrics().density;
        BottomSheetDialog sheet = new BottomSheetDialog(ctx, R.style.Theme_Dokan_BottomSheetDialog);
        activeMoreUnitsSheet = sheet;
        sheet.setOnDismissListener(dialog -> {
            if (activeMoreUnitsSheet == sheet) activeMoreUnitsSheet = null;
        });

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_dokan_bottom_sheet);
        int pad = (int) (20 * d);
        root.setPadding(pad, (int) (14 * d), pad, pad);

        TextView title = new TextView(ctx);
        title.setText(item.product.name);
        title.setTextSize(17f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ctx.getColor(R.color.dokan_text));
        root.addView(title);

        TextView sub = new TextView(ctx);
        sub.setText("Pilih satuan jual · Stok " + item.product.stockQty + " "
                + item.product.baseUnit.toLowerCase(Locale.ROOT));
        sub.setTextSize(13f);
        sub.setTextColor(ctx.getColor(R.color.dokan_muted));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = (int) (4 * d);
        subLp.bottomMargin = (int) (12 * d);
        sub.setLayoutParams(subLp);
        root.addView(sub);

        CartState state = viewModel.getCartValue();
        int usedBase = state.baseUnitsInCartForProduct(item.product.productId);
        int availBase = Math.max(0, item.product.stockQty - usedBase);

        for (ProductUnitEntity u : item.units) {
            CartItem ci = state.findByKey(item.product.productId + "::" + u.unitId);
            boolean canAdd = availBase >= u.conversionQty;

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight((int) (54 * d));
            row.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
            row.setBackgroundResource(ci != null
                    ? R.drawable.bg_kasa_unit_selected
                    : R.drawable.bg_kasa_unit_unselected);
            row.setAlpha(canAdd ? 1f : 0.45f);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = (int) (8 * d);
            row.setLayoutParams(rlp);

            LinearLayout left = new LinearLayout(ctx);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvUName = new TextView(ctx);
            tvUName.setText(ci != null ? (ci.qty + " " + u.unitName) : u.unitName);
            tvUName.setTextSize(14f);
            tvUName.setTypeface(null, Typeface.BOLD);
            tvUName.setTextColor(ctx.getColor(R.color.dokan_text));
            left.addView(tvUName);

            if (u.conversionQty > 1) {
                TextView tvConv = new TextView(ctx);
                tvConv.setText("Isi " + u.conversionQty + " " + item.product.baseUnit.toLowerCase(Locale.ROOT));
                tvConv.setTextSize(12f);
                tvConv.setTextColor(ctx.getColor(R.color.dokan_muted));
                left.addView(tvConv);
            }

            TextView tvPrice = new TextView(ctx);
            tvPrice.setText(CurrencyFormatter.formatRupiah(u.unitPrice));
            tvPrice.setFontFeatureSettings("tnum");
            tvPrice.setTextSize(14f);
            tvPrice.setTypeface(null, Typeface.BOLD);
            tvPrice.setTextColor(ctx.getColor(R.color.dokan_text));

            row.addView(left);
            row.addView(tvPrice);
            if (canAdd) {
                row.setOnClickListener(v -> {
                    addUnitToCart(item.product, u);
                    sheet.dismiss();
                });
            }
            root.addView(row);
        }

        sheet.setContentView(root);
        sheet.show();
    }

    /** Pemicu scan barcode dari header. */
    public void openBarcodeScannerFromHeader() {
        showBarcodeScannerDialog();
    }

    private void showBarcodeScannerDialog() {
        scanner.show(true, (view, code) -> tryBarcodeScan(code, false, (message, added) -> {
            TextView status = view.findViewById(R.id.tvScannerStatus);
            status.setText(message);
            showScannedCart(view);
        }), view -> {
            showScannedCart(view);
            view.findViewById(R.id.btnScannerProceedCheckout).setOnClickListener(btn -> {
                if (viewModel.getCartValue().isEmpty()) {
                    Toast.makeText(requireContext(), "Pindai barang terlebih dahulu.", Toast.LENGTH_SHORT).show();
                    return;
                }
                scanner.dismiss();
                if (tabletCartHolder == null) openPhoneCartBottomSheet(true);
                else tabletCartHolder.setStage(true);
            });
        });
    }

    private void showScannedCart(View view) {
        CartState cart = viewModel.getCartValue();
        TextView count = view.findViewById(R.id.tvScannerCartCount);
        TextView total = view.findViewById(R.id.tvScannerCartTotal);
        count.setText(formatCartCountLabel(cart));
        total.setText(CurrencyFormatter.formatRupiah(cart.getTotalAmount()));
    }

    private interface ScanFeedback {
        void onResult(@NonNull String message, boolean added);
    }

    private void tryBarcodeScan(
            @NonNull String rawBarcode,
            boolean silentIfNotFound,
            @Nullable ScanFeedback callback) {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;
        viewModel.runIo(() -> {
            ProductEntity matched = viewModel.getDatabase().productDao()
                    .findByBarcode(store.storeId, rawBarcode);
            ProductWithUnits pw = matched != null
                    ? viewModel.getDatabase().productDao().getProductWithUnits(matched.productId)
                    : null;
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null) return;
                if (pw == null || pw.getBaseUnitEntry() == null) {
                    if (!silentIfNotFound) {
                        scanner.dismiss();
                        if (etScannerInput != null) etScannerInput.setText("");
                        if (rvScannerSuggestions != null) rvScannerSuggestions.setVisibility(View.GONE);
                        openQuickAddProductForBarcode(rawBarcode);
                    }
                    return;
                }
                if (!viewModel.getBarcodeDebouncer().shouldAccept(rawBarcode)) {
                    String msg = "Barang baru saja dipindai. Tunggu sebentar atau pindai barang lain.";
                    if (callback != null) callback.onResult(msg, false);
                    else Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
                    return;
                }
                CartMutationResult res = viewModel.addToCart(pw.product, pw.getBaseUnitEntry(), 1);
                if (res.success && res.item != null) {
                    selectedScannerKey = res.item.getKey();
                }
                String msg = res.success
                        ? "Masuk keranjang: +1 " + pw.product.name + " (" + pw.getBaseUnitEntry().unitName + ")"
                        : (res.errorMessage != null ? res.errorMessage : "Gagal menambahkan barang.");
                if (callback != null) callback.onResult(msg, res.success);
                else Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
            });
        });
    }

    /**
     * Saat barcode belum terdaftar dipindai di Kasir, langsung buka Tambah Barang dengan barcode
     * terisi otomatis; setelah disimpan, barang langsung masuk keranjang dan pembayaran berlanjut.
     */
    private void openQuickAddProductForBarcode(@NonNull String scannedBarcode) {
        if (!isAdded() || (activeQuickAddDialog != null && activeQuickAddDialog.isShowing())) return;
        final Dialog[] ref = new Dialog[1];
        ref[0] = ProductFormDialogHelper.showQuickAddForScannedBarcode(
                this,
                viewModel,
                scanner,
                photoPickerBridge,
                scannedBarcode,
                (saved, addMore) -> {
                    ProductUnitEntity base = saved.getBaseUnitEntry();
                    if (base != null) {
                        CartMutationResult res = viewModel.addToCart(saved.product, base, 1);
                        if (res.success && res.item != null) {
                            selectedScannerKey = res.item.getKey();
                            showScannerFeedback("Tersimpan & masuk keranjang: +1 " + saved.product.name);
                            Toast.makeText(requireContext(),
                                    "\"" + saved.product.name + "\" tersimpan dan masuk ke keranjang.",
                                    Toast.LENGTH_SHORT).show();
                        } else if (res.errorMessage != null) {
                            Toast.makeText(requireContext(), res.errorMessage, Toast.LENGTH_LONG).show();
                        }
                    } else {
                        Toast.makeText(requireContext(),
                                "\"" + saved.product.name + "\" berhasil disimpan.", Toast.LENGTH_SHORT).show();
                    }
                },
                () -> {
                    if (activeQuickAddDialog == ref[0]) activeQuickAddDialog = null;
                });
        activeQuickAddDialog = ref[0];
    }

    private void addUnitToCart(@NonNull ProductEntity product, @NonNull ProductUnitEntity unit) {
        CartMutationResult res = viewModel.addToCart(product, unit, 1);
        if (res.success && res.item != null) {
            selectedScannerKey = res.item.getKey();
        } else if (!res.success && res.errorMessage != null) {
            Toast.makeText(requireContext(), res.errorMessage, Toast.LENGTH_SHORT).show();
        }
    }

    @Nullable
    private CartItem resolveSelectedScannerItem(@NonNull CartState state) {
        if (state.isEmpty()) return null;
        if (selectedScannerKey != null) {
            CartItem found = state.findByKey(selectedScannerKey);
            if (found != null) return found;
        }
        return state.items.get(state.items.size() - 1);
    }

    private void renderScannerTable(@NonNull CartState state) {
        if (scannerCartAdapter == null) return;
        CartItem active = resolveSelectedScannerItem(state);
        selectedScannerKey = active != null ? active.getKey() : null;
        scannerCartAdapter.submitList(state.items, selectedScannerKey);
        boolean empty = state.isEmpty();
        if (panelScannerEmpty != null) panelScannerEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (btnScannerEditQty != null) btnScannerEditQty.setEnabled(!empty);
        if (btnScannerRemoveItem != null) btnScannerRemoveItem.setEnabled(!empty);
        if (!empty && selectedScannerKey != null) {
            for (int i = 0; i < state.items.size(); i++) {
                if (selectedScannerKey.equals(state.items.get(i).getKey())) {
                    rvScannerCartTable.scrollToPosition(i);
                    break;
                }
            }
        }
    }

    private void openScannerEditQtyDialog() {
        CartState state = viewModel.getCartValue();
        CartItem target = resolveSelectedScannerItem(state);
        if (target == null || !isAdded()) return;
        if (activeQtyDialog != null && activeQtyDialog.isShowing()) {
            activeQtyDialog.dismiss();
        }

        Context ctx = requireContext();
        float d = getResources().getDisplayMetrics().density;
        EditText etQty = new EditText(ctx);
        etQty.setInputType(InputType.TYPE_CLASS_NUMBER);
        etQty.setText(String.valueOf(target.qty));
        etQty.setSelection(etQty.getText().length());
        etQty.setHint("Jumlah (" + target.unit.unitName + ")");
        etQty.setFontFeatureSettings("tnum");
        int pad = (int) (16 * d);
        etQty.setPadding(pad, pad, pad, pad);

        activeQtyDialog = new MaterialAlertDialogBuilder(ctx)
                .setTitle("Ubah jumlah: " + target.product.name)
                .setMessage("Satuan: " + target.unit.unitName
                        + " · Harga: " + CurrencyFormatter.formatRupiah(target.unit.unitPrice)
                        + "\nMasukkan 0 untuk menghapus baris.")
                .setView(etQty)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, (dialog, which) -> {
                    String raw = etQty.getText() != null ? etQty.getText().toString().trim() : "";
                    Long parsed = CurrencyFormatter.parseRupiah(raw);
                    int nextQty = parsed == null ? target.qty : (int) Math.min(Integer.MAX_VALUE, Math.max(0L, parsed));
                    CartMutationResult res = viewModel.updateCartQty(target.getKey(), nextQty);
                    if (!res.success && res.errorMessage != null) {
                        Toast.makeText(ctx, res.errorMessage, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void removeSelectedScannerItem() {
        CartItem target = resolveSelectedScannerItem(viewModel.getCartValue());
        if (target == null) return;
        viewModel.removeCartItem(target.getKey());
        showScannerFeedback("Dihapus: " + target.product.name);
    }

    private void openPhoneCartBottomSheet(boolean startOnPayStage) {
        if (!isAdded()) return;
        if (activeCartSheet != null && activeCartSheet.isShowing()) {
            if (sheetCartHolder != null) sheetCartHolder.setStage(startOnPayStage);
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        View content = LayoutInflater.from(requireContext()).inflate(R.layout.view_cart_panel, null, false);
        dialog.setContentView(content);
        activeCartSheet = dialog;
        sheetCartHolder = new CartPanelHolder(content, dialog::dismiss, startOnPayStage, defaultCheckoutMethod);
        sheetCartHolder.render(viewModel.getCartValue());
        dialog.setOnDismissListener(d -> {
            sheetCartHolder = null;
            activeCartSheet = null;
        });
        dialog.show();
    }

    @NonNull
    private static String formatCartCountLabel(@NonNull CartState state) {
        int lineCount = state.items.size();
        int totalQty = state.getTotalQty();
        if (lineCount > 0 && lineCount != totalQty) {
            return lineCount + " produk · " + totalQty + " item";
        }
        return totalQty + " item";
    }

    private void renderCartState(@Nullable CartState state) {
        if (state == null) return;
        productAdapter.updateCartState(state);
        renderScannerTable(state);

        if (stickyCartBar != null && tvStickyCartCount != null && tvStickyCartTotal != null) {
            boolean showBar = !state.isEmpty();
            stickyCartBar.setVisibility(showBar ? View.VISIBLE : View.GONE);
            tvStickyCartCount.setText(formatCartCountLabel(state));
            tvStickyCartTotal.setText(CurrencyFormatter.formatRupiah(state.getTotalAmount()));
        }
        if (tabletCartHolder != null) tabletCartHolder.render(state);
        if (sheetCartHolder != null) {
            if (state.isEmpty() && activeCartSheet != null && activeCartSheet.isShowing()) {
                activeCartSheet.dismiss();
            } else {
                sheetCartHolder.render(state);
            }
        }
    }

    /** Memo & Receipt Bottom Sheet KASA dengan toggle Nota WhatsApp | Struk Thermal. */
    private void showCheckoutSuccessDialog(@NonNull CheckoutRepository.CheckoutReceipt receipt) {
        if (!isAdded()) return;
        String waText = ReceiptFormatter.formatWhatsAppReceipt(receipt);
        String thermalText = buildThermalPreviewText(receipt);
        byte[] escPos = ReceiptFormatter.buildEscPosBytes(receipt, null);

        if (activeReceiptSheet != null && activeReceiptSheet.isShowing()) {
            activeReceiptSheet.dismiss();
        }
        BottomSheetDialog sheet = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        activeReceiptSheet = sheet;
        sheet.setOnDismissListener(d -> {
            if (activeReceiptSheet == sheet) activeReceiptSheet = null;
        });
        View dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_receipt_preview, null, false);
        sheet.setContentView(dialogView);

        TextView tvHeadline = dialogView.findViewById(R.id.tvReceiptHeadline);
        TextView tvTotalSummary = dialogView.findViewById(R.id.tvReceiptTotalSummary);
        MaterialButton btnModeWa = dialogView.findViewById(R.id.btnReceiptModeWa);
        MaterialButton btnModeThermal = dialogView.findViewById(R.id.btnReceiptModeThermal);
        TextView tvBody = dialogView.findViewById(R.id.tvDialogReceiptBody);
        TextView tvMeta = dialogView.findViewById(R.id.tvDialogEscPosMeta);

        tvHeadline.setText("Pembayaran Berhasil");
        if (tvTotalSummary != null) {
            tvTotalSummary.setText(CurrencyFormatter.formatRupiah(receipt.transaction.totalAmount));
            tvTotalSummary.setVisibility(View.VISIBLE);
        }
        tvMeta.setText("Format struk thermal " + receipt.store.paperSize + "mm siap cetak");

        Runnable[] syncToggle = new Runnable[1];
        final boolean[] showThermal = {false};
        syncToggle[0] = () -> {
            int activeBg = requireContext().getColor(R.color.dokan_primary);
            int activeFg = requireContext().getColor(R.color.dokan_on_primary);
            int inactiveFg = requireContext().getColor(R.color.dokan_muted_on_soft);
            if (btnModeWa != null && btnModeThermal != null) {
                if (showThermal[0]) {
                    btnModeThermal.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                    btnModeThermal.setTextColor(activeFg);
                    btnModeWa.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                    btnModeWa.setTextColor(inactiveFg);
                } else {
                    btnModeWa.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                    btnModeWa.setTextColor(activeFg);
                    btnModeThermal.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                    btnModeThermal.setTextColor(inactiveFg);
                }
            }
            tvBody.setText(showThermal[0] ? thermalText : waText);
        };
        if (btnModeWa != null) {
            btnModeWa.setOnClickListener(v -> { showThermal[0] = false; syncToggle[0].run(); });
        }
        if (btnModeThermal != null) {
            btnModeThermal.setOnClickListener(v -> { showThermal[0] = true; syncToggle[0].run(); });
        }
        syncToggle[0].run();

        dialogView.findViewById(R.id.btnReceiptPrint).setOnClickListener(v -> printer.send(v, viewModel, escPos));
        dialogView.findViewById(R.id.btnReceiptShareWa).setOnClickListener(v -> {
            try {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_SUBJECT, "Struk " + receipt.transaction.invoiceNo);
                send.putExtra(Intent.EXTRA_TEXT, waText);
                startActivity(Intent.createChooser(send, "Kirim Nota WhatsApp"));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(requireContext(), "Tidak ada aplikasi untuk membagikan nota.", Toast.LENGTH_SHORT).show();
            }
        });
        dialogView.findViewById(R.id.btnReceiptNewTrx).setOnClickListener(v -> sheet.dismiss());
        sheet.show();
    }

    @NonNull
    private static String buildThermalPreviewText(@NonNull CheckoutRepository.CheckoutReceipt receipt) {
        int width = receipt.store.paperSize == PosConstants.PAPER_SIZE_80MM ? 48 : 32;
        String div = new String(new char[width]).replace('\0', '-');
        String header = receipt.store.receiptHeader.trim().isEmpty()
                ? receipt.store.storeName.toUpperCase(Locale.ROOT)
                : receipt.store.receiptHeader.trim();
        String footer = receipt.store.receiptFooter.trim().isEmpty()
                ? "Terima kasih telah berbelanja!"
                : receipt.store.receiptFooter.trim();

        StringBuilder sb = new StringBuilder();
        sb.append(header).append('\n');
        if (!receipt.store.address.trim().isEmpty()) {
            sb.append(receipt.store.address.trim()).append('\n');
        }
        sb.append(div).append('\n');
        sb.append("No   : ").append(receipt.transaction.invoiceNo).append('\n');
        sb.append("Tgl  : ").append(ReceiptFormatter.formatReceiptTimestamp(receipt.transaction.trxDate)).append('\n');
        sb.append("Kasir: ").append(receipt.cashierName).append('\n');
        sb.append(div).append('\n');
        for (TransactionItemEntity item : receipt.items) {
            sb.append(item.productNameSnapshot).append('\n');
            String qtyPrice = item.qty + " " + item.unitNameSnapshot + " x "
                    + CurrencyFormatter.formatRupiah(item.sellPriceSnapshot);
            sb.append(ReceiptFormatter.leftRight(qtyPrice, CurrencyFormatter.formatRupiah(item.lineSubtotal), width))
                    .append('\n');
            if (item.itemDiscount > 0L) {
                sb.append(ReceiptFormatter.leftRight("  Diskon", "-" + CurrencyFormatter.formatRupiah(item.itemDiscount), width))
                        .append('\n');
            }
        }
        sb.append(div).append('\n');
        sb.append(ReceiptFormatter.leftRight("Subtotal", CurrencyFormatter.formatRupiah(receipt.transaction.subtotal), width)).append('\n');
        if (receipt.transaction.discountAmount > 0L) {
            sb.append(ReceiptFormatter.leftRight("Diskon Nota", "-" + CurrencyFormatter.formatRupiah(receipt.transaction.discountAmount), width)).append('\n');
        }
        sb.append(ReceiptFormatter.leftRight("TOTAL", CurrencyFormatter.formatRupiah(receipt.transaction.totalAmount), width)).append('\n');
        sb.append(ReceiptFormatter.leftRight("Metode", receipt.transaction.paymentMethod, width)).append('\n');
        if (PosConstants.PaymentMethod.TUNAI.equals(receipt.transaction.paymentMethod)) {
            sb.append(ReceiptFormatter.leftRight("Bayar", CurrencyFormatter.formatRupiah(receipt.transaction.paidAmount), width)).append('\n');
            sb.append(ReceiptFormatter.leftRight("Kembali", CurrencyFormatter.formatRupiah(receipt.transaction.changeAmount), width)).append('\n');
        } else if (PosConstants.PaymentMethod.KASBON.equals(receipt.transaction.paymentMethod) && receipt.kasbon != null) {
            sb.append(ReceiptFormatter.leftRight("Pelanggan", receipt.kasbon.customerName, width)).append('\n');
        }
        sb.append(div).append('\n');
        sb.append(footer);
        return sb.toString();
    }

    @Override
    public void onDestroyView() {
        loadProductsSeq.incrementAndGet();
        scannerSearchSeq.incrementAndGet();
        catalog = null;
        super.onDestroyView();
        mainHandler.removeCallbacks(searchDebounceRunnable);
        mainHandler.removeCallbacks(scannerSuggestDebounceRunnable);
        if (activeCartSheet != null && activeCartSheet.isShowing()) activeCartSheet.dismiss();
        if (activeMoreUnitsSheet != null && activeMoreUnitsSheet.isShowing()) activeMoreUnitsSheet.dismiss();
        if (activeReceiptSheet != null && activeReceiptSheet.isShowing()) activeReceiptSheet.dismiss();
        if (activeQtyDialog != null && activeQtyDialog.isShowing()) activeQtyDialog.dismiss();
        if (activeQuickAddDialog != null && activeQuickAddDialog.isShowing()) activeQuickAddDialog.dismiss();
        scanner.dismiss();
        tabletCartHolder = null;
        sheetCartHolder = null;
        activeCartSheet = null;
        activeMoreUnitsSheet = null;
        activeReceiptSheet = null;
        activeQtyDialog = null;
        activeQuickAddDialog = null;
        pendingPhotoPickCallback = null;
    }

    @NonNull
    private static List<Long> buildSmartCashSuggestions(long total) {
        List<Long> picks = new ArrayList<>();
        if (total <= 0L) {
            picks.add(0L);
            return picks;
        }
        picks.add(total);
        long[] steps = {5_000L, 10_000L, 20_000L, 50_000L, 100_000L};
        for (long step : steps) {
            long rounded = ((total + step - 1L) / step) * step;
            if (rounded > total && !picks.contains(rounded)) {
                picks.add(rounded);
            }
            if (picks.size() >= 4) break;
        }
        long[] fixed = {100_000L, 200_000L};
        for (long f : fixed) {
            if (picks.size() >= 4) break;
            if (f > total && !picks.contains(f)) picks.add(f);
        }
        return picks;
    }

    /** Adapter saran pencarian cepat saat mengetik nama barang di Mode Pemindai. */
    private static final class ScannerSuggestionAdapter extends RecyclerView.Adapter<ScannerSuggestionAdapter.VH> {
        interface Listener {
            void onPick(@NonNull ProductWithUnits product);
        }

        private final List<ProductWithUnits> items = new ArrayList<>();
        private final Listener listener;

        ScannerSuggestionAdapter(@NonNull Listener listener) {
            this.listener = listener;
        }

        void submitList(@NonNull List<ProductWithUnits> next) {
            items.clear();
            items.addAll(next);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context ctx = parent.getContext();
            float d = ctx.getResources().getDisplayMetrics().density;
            LinearLayout row = new LinearLayout(ctx);
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight((int) (48 * d));
            int padH = (int) (12 * d);
            int padV = (int) (8 * d);
            row.setPadding(padH, padV, padH, padV);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView tvName = new TextView(ctx);
            tvName.setTextSize(14f);
            tvName.setTypeface(null, Typeface.BOLD);
            tvName.setTextColor(ctx.getColor(R.color.dokan_text));
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            TextView tvMeta = new TextView(ctx);
            tvMeta.setTextSize(12f);
            tvMeta.setTextColor(ctx.getColor(R.color.dokan_muted));
            tvMeta.setMaxLines(1);
            col.addView(tvName);
            col.addView(tvMeta);

            TextView tvPrice = new TextView(ctx);
            tvPrice.setTextSize(13f);
            tvPrice.setFontFeatureSettings("tnum");
            tvPrice.setTypeface(null, Typeface.BOLD);
            tvPrice.setTextColor(ctx.getColor(R.color.dokan_primary));

            row.addView(col);
            row.addView(tvPrice);
            return new VH(row, tvName, tvMeta, tvPrice);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            ProductWithUnits pw = items.get(position);
            holder.tvName.setText(pw.product.name);
            String code = pw.product.barcode != null && !pw.product.barcode.isEmpty()
                    ? pw.product.barcode + " · "
                    : "";
            holder.tvMeta.setText(code + "Stok " + pw.product.stockQty + " "
                    + pw.product.baseUnit.toLowerCase(Locale.ROOT));
            holder.tvPrice.setText(CurrencyFormatter.formatRupiah(pw.product.sellPrice));
            holder.itemView.setEnabled(pw.product.stockQty > 0);
            holder.itemView.setAlpha(pw.product.stockQty > 0 ? 1f : 0.45f);
            holder.itemView.setOnClickListener(v -> listener.onPick(pw));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final TextView tvName;
            final TextView tvMeta;
            final TextView tvPrice;

            VH(@NonNull View itemView, @NonNull TextView tvName, @NonNull TextView tvMeta, @NonNull TextView tvPrice) {
                super(itemView);
                this.tvName = tvName;
                this.tvMeta = tvMeta;
                this.tvPrice = tvPrice;
            }
        }
    }

    /** Pengikat panel Cart & Checkout Bottom Sheet (Ponsel) & Panel Live (Tablet). */
    private final class CartPanelHolder {
        private final TextView tvHeaderTitle;
        @Nullable private final TextView tvHeaderSubtitle;
        private final TextView tvEmptyState;
        private final View panelStageTabs;
        private final MaterialButton btnStageReview;
        private final MaterialButton btnStagePay;
        private final View panelStageReview;
        private final View panelStagePay;
        private final RecyclerView rvItems;
        private final TextInputEditText etOrderDiscount;

        private final TextView tvPayStageItemCount;
        private final TextView tvPayStageTotal;

        private final MaterialCardView cardPayTunai;
        private final MaterialCardView cardPayTransfer;
        private final MaterialCardView cardPayQris;
        private final MaterialCardView cardPayKasbon;
        private final ImageView ivPayTunai, ivPayTransfer, ivPayQris, ivPayKasbon;
        private final TextView tvPayTunai, tvPayTransfer, tvPayQris, tvPayKasbon;

        private final View panelTunai;
        private final ChipGroup chipGroupSmartCash;
        private final View panelTransferInfo;
        private final View panelQrisCard;
        private final ImageView ivQrisStaticImage;
        private final TextView tvQrisAmountHint;
        private final View panelKasbon;
        @Nullable private String boundQrisPath;

        private final TextInputEditText etPaidAmount;
        private final TextView tvChangePreview;
        private final TextInputEditText etKasbonName;
        private final TextInputEditText etKasbonPhone;
        private final TextInputEditText etKasbonAddress;
        private final TextView tvSubtotal;
        private final TextView tvDiscount;
        private final TextView tvTotal;
        private final MaterialButton btnClear;
        private final MaterialButton btnCheckout;
        private final CartItemAdapter adapter;
        @Nullable private final Runnable onSuccessDismiss;

        private boolean onPayStage;
        private long lastSmartCashTotal = -1L;
        private String selectedMethod = PosConstants.PaymentMethod.TUNAI;
        private boolean updatingProgrammatically = false;

        CartPanelHolder(
                @NonNull View root,
                @Nullable Runnable onSuccessDismiss,
                boolean startOnPayStage,
                @NonNull String initialMethod) {
            this.onSuccessDismiss = onSuccessDismiss;
            this.onPayStage = startOnPayStage;
            View dragHandle = root.findViewById(R.id.cartDragHandle);
            if (dragHandle != null && onSuccessDismiss == null) {
                dragHandle.setVisibility(View.GONE);
            }
            tvHeaderTitle = root.findViewById(R.id.tvCartHeaderTitle);
            tvHeaderSubtitle = root.findViewById(R.id.tvCartHeaderSubtitle);
            tvEmptyState = root.findViewById(R.id.tvCartEmptyState);
            panelStageTabs = root.findViewById(R.id.panelCartStageTabs);
            btnStageReview = root.findViewById(R.id.btnCartStageReview);
            btnStagePay = root.findViewById(R.id.btnCartStagePay);
            panelStageReview = root.findViewById(R.id.panelCartStageReview);
            panelStagePay = root.findViewById(R.id.cartCheckoutSection);

            rvItems = root.findViewById(R.id.rvCartItems);
            etOrderDiscount = root.findViewById(R.id.etOrderDiscount);

            tvPayStageItemCount = root.findViewById(R.id.tvPayStageItemCount);
            tvPayStageTotal = root.findViewById(R.id.tvPayStageTotal);

            cardPayTunai = root.findViewById(R.id.cardPayTunai);
            cardPayTransfer = root.findViewById(R.id.cardPayTransfer);
            cardPayQris = root.findViewById(R.id.cardPayQris);
            cardPayKasbon = root.findViewById(R.id.cardPayKasbon);
            ivPayTunai = root.findViewById(R.id.ivPayTunai);
            ivPayTransfer = root.findViewById(R.id.ivPayTransfer);
            ivPayQris = root.findViewById(R.id.ivPayQris);
            ivPayKasbon = root.findViewById(R.id.ivPayKasbon);
            tvPayTunai = root.findViewById(R.id.tvPayTunai);
            tvPayTransfer = root.findViewById(R.id.tvPayTransfer);
            tvPayQris = root.findViewById(R.id.tvPayQris);
            tvPayKasbon = root.findViewById(R.id.tvPayKasbon);

            panelTunai = root.findViewById(R.id.panelTunai);
            chipGroupSmartCash = root.findViewById(R.id.chipGroupSmartCash);
            panelTransferInfo = root.findViewById(R.id.panelTransferInfo);
            panelQrisCard = root.findViewById(R.id.panelQrisCard);
            ivQrisStaticImage = root.findViewById(R.id.ivQrisStaticImage);
            tvQrisAmountHint = root.findViewById(R.id.tvQrisAmountHint);
            panelKasbon = root.findViewById(R.id.panelKasbonCustomer);

            etPaidAmount = root.findViewById(R.id.etPaidAmount);
            tvChangePreview = root.findViewById(R.id.tvChangePreview);
            etKasbonName = root.findViewById(R.id.etKasbonName);
            etKasbonPhone = root.findViewById(R.id.etKasbonPhone);
            etKasbonAddress = root.findViewById(R.id.etKasbonAddress);
            tvSubtotal = root.findViewById(R.id.tvCartSubtotal);
            tvDiscount = root.findViewById(R.id.tvCartDiscount);
            tvTotal = root.findViewById(R.id.tvCartTotal);
            btnClear = root.findViewById(R.id.btnCartClear);
            btnCheckout = root.findViewById(R.id.btnProcessCheckout);

            adapter = new CartItemAdapter(new CartItemAdapter.Listener() {
                @Override
                public void onQtyChange(@NonNull CartItem item, int nextQty) {
                    CartMutationResult res = viewModel.updateCartQty(item.getKey(), nextQty);
                    if (!res.success && res.errorMessage != null) {
                        Toast.makeText(requireContext(), res.errorMessage, Toast.LENGTH_SHORT).show();
                    }
                }

                @Override
                public boolean onApplyDiscount(@NonNull CartItem item, long discount) {
                    CartMutationResult res = viewModel.setCartItemDiscount(item.getKey(), discount);
                    if (!res.success && res.errorMessage != null) {
                        Toast.makeText(requireContext(), res.errorMessage, Toast.LENGTH_SHORT).show();
                    }
                    return res.success;
                }
            });
            rvItems.setLayoutManager(new LinearLayoutManager(requireContext()));
            rvItems.setAdapter(adapter);

            btnClear.setOnClickListener(v -> viewModel.clearCart());
            btnStageReview.setOnClickListener(v -> setStage(false));
            btnStagePay.setOnClickListener(v -> setStage(true));
            root.findViewById(R.id.btnCartGotoPay).setOnClickListener(v -> setStage(true));
            root.findViewById(R.id.btnBackToReview).setOnClickListener(v -> setStage(false));

            cardPayTunai.setOnClickListener(v -> selectMethod(PosConstants.PaymentMethod.TUNAI));
            cardPayTransfer.setOnClickListener(v -> selectMethod(PosConstants.PaymentMethod.TRANSFER));
            cardPayQris.setOnClickListener(v -> selectMethod(PosConstants.PaymentMethod.QRIS));
            cardPayKasbon.setOnClickListener(v -> selectMethod(PosConstants.PaymentMethod.KASBON));

            etOrderDiscount.addTextChangedListener(new SimpleWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    if (updatingProgrammatically) return;
                    Long val = CurrencyFormatter.parseRupiah(s != null ? s.toString() : "0");
                    long disc = val == null ? 0L : Math.max(0L, val);
                    long subtotal = viewModel.getCartValue().getSubtotal();
                    if (disc > subtotal) {
                        disc = subtotal;
                        updatingProgrammatically = true;
                        String clampedText = String.valueOf(disc);
                        etOrderDiscount.setText(clampedText);
                        etOrderDiscount.setSelection(clampedText.length());
                        updatingProgrammatically = false;
                        Toast.makeText(requireContext(),
                                "Diskon nota dibatasi maksimal subtotal (" + CurrencyFormatter.formatRupiah(subtotal) + ").",
                                Toast.LENGTH_SHORT).show();
                    }
                    CartMutationResult res = viewModel.setCartOrderDiscount(disc);
                    if (!res.success && res.errorMessage != null) {
                        Toast.makeText(requireContext(), res.errorMessage, Toast.LENGTH_SHORT).show();
                    }
                }
            });

            etPaidAmount.addTextChangedListener(new SimpleWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    updateChangePreview(viewModel.getCartValue());
                }
            });

            btnCheckout.setOnClickListener(v -> submitCheckout());
            selectMethod(initialMethod);
            if (startOnPayStage) {
                CartState s = viewModel.getCartValue();
                etPaidAmount.setText(String.valueOf(s.getTotalAmount()));
            }
        }

        void setStage(boolean payStage) {
            this.onPayStage = payStage;
            if (payStage) {
                CartState s = viewModel.getCartValue();
                Long cur = CurrencyFormatter.parseRupiah(
                        etPaidAmount.getText() != null ? etPaidAmount.getText().toString() : "");
                if (cur == null || cur < s.getTotalAmount()) {
                    etPaidAmount.setText(String.valueOf(s.getTotalAmount()));
                }
            }
            render(viewModel.getCartValue());
        }

        void selectMethod(@NonNull String method) {
            selectedMethod = method;
            stylePayCard(cardPayTunai, ivPayTunai, tvPayTunai, PosConstants.PaymentMethod.TUNAI.equals(method));
            stylePayCard(cardPayTransfer, ivPayTransfer, tvPayTransfer, PosConstants.PaymentMethod.TRANSFER.equals(method));
            stylePayCard(cardPayQris, ivPayQris, tvPayQris, PosConstants.PaymentMethod.QRIS.equals(method));
            stylePayCard(cardPayKasbon, ivPayKasbon, tvPayKasbon, PosConstants.PaymentMethod.KASBON.equals(method));

            panelTunai.setVisibility(PosConstants.PaymentMethod.TUNAI.equals(method) ? View.VISIBLE : View.GONE);
            panelTransferInfo.setVisibility(PosConstants.PaymentMethod.TRANSFER.equals(method) ? View.VISIBLE : View.GONE);
            panelQrisCard.setVisibility(PosConstants.PaymentMethod.QRIS.equals(method) ? View.VISIBLE : View.GONE);
            panelKasbon.setVisibility(PosConstants.PaymentMethod.KASBON.equals(method) ? View.VISIBLE : View.GONE);
            if (PosConstants.PaymentMethod.QRIS.equals(method)) {
                bindQrisStaticImage();
            }
            updateChangePreview(viewModel.getCartValue());
        }

        private void bindQrisStaticImage() {
            if (ivQrisStaticImage == null || !isAdded()) return;
            StoreEntity store = viewModel.getStoreValue();
            String path = store != null ? store.qrisImagePath : null;
            if (path == null || path.trim().isEmpty()) {
                boundQrisPath = null;
                ivQrisStaticImage.setImageResource(R.drawable.ic_qris);
                ivQrisStaticImage.setColorFilter(requireContext().getColor(R.color.dokan_text));
                return;
            }
            final String versionKey = StoreMediaHelper.getMediaVersionKey(path);
            if (versionKey != null && versionKey.equals(boundQrisPath)) return;
            boundQrisPath = versionKey;
            final Context appContext = requireContext().getApplicationContext();
            viewModel.runIo(() -> {
                Bitmap bmp = StoreMediaHelper.loadStoredBitmap(appContext, path, 512);
                mainHandler.post(() -> {
                    if (!isAdded() || getView() == null) return;
                    if (versionKey == null || !versionKey.equals(boundQrisPath)) return;
                    if (bmp != null) {
                        ivQrisStaticImage.clearColorFilter();
                        ivQrisStaticImage.setImageBitmap(bmp);
                    } else {
                        boundQrisPath = null;
                        ivQrisStaticImage.setImageResource(R.drawable.ic_qris);
                        ivQrisStaticImage.setColorFilter(requireContext().getColor(R.color.dokan_text));
                    }
                });
            });
        }

        private void stylePayCard(
                @NonNull MaterialCardView card,
                @NonNull ImageView iv,
                @NonNull TextView tv,
                boolean active) {
            float d = getResources().getDisplayMetrics().density;
            int activeBg = requireContext().getColor(R.color.dokan_primary_soft);
            int activeStroke = requireContext().getColor(R.color.kasa_accent);
            int activeFg = requireContext().getColor(R.color.dokan_primary_on_soft);
            int panel = requireContext().getColor(R.color.dokan_panel);
            int border = requireContext().getColor(R.color.dokan_border);
            int ink = requireContext().getColor(R.color.dokan_text);
            int muted = requireContext().getColor(R.color.dokan_muted);

            card.setCardBackgroundColor(active ? activeBg : panel);
            card.setStrokeColor(active ? activeStroke : border);
            card.setStrokeWidth((int) ((active ? 1.5f : 1f) * d));
            iv.setColorFilter(active ? activeFg : muted);
            tv.setTextColor(active ? activeFg : ink);
        }

        private void renderSmartCashChips(long total) {
            if (total == lastSmartCashTotal) return;
            lastSmartCashTotal = total;
            chipGroupSmartCash.removeAllViews();
            List<Long> suggestions = buildSmartCashSuggestions(total);
            float density = getResources().getDisplayMetrics().density;
            float radius = getResources().getDimension(R.dimen.radius_input);
            for (int i = 0; i < suggestions.size(); i++) {
                long amt = suggestions.get(i);
                Chip chip = new Chip(requireContext());
                chip.setId(View.generateViewId());
                chip.setText(i == 0
                        ? "Uang Pas (" + CurrencyFormatter.formatRupiah(amt) + ")"
                        : CurrencyFormatter.formatRupiah(amt));
                chip.setCheckable(false);
                chip.setEnsureMinTouchTargetSize(true);
                chip.setChipMinHeight(40f * density);
                chip.setShapeAppearanceModel(ShapeAppearanceModel.builder().setAllCornerSizes(radius).build());
                chip.setChipBackgroundColor(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_panel_soft)));
                chip.setChipStrokeColor(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_border)));
                chip.setChipStrokeWidth(density);
                chip.setTextColor(requireContext().getColor(R.color.dokan_text));
                chip.setTextSize(12f);
                chip.setFontFeatureSettings("tnum");
                chip.setOnClickListener(v -> etPaidAmount.setText(String.valueOf(amt)));
                chipGroupSmartCash.addView(chip);
            }
        }

        void render(@NonNull CartState state) {
            adapter.submitList(state.items);
            boolean empty = state.isEmpty();
            if (empty) onPayStage = false;

            tvHeaderTitle.setText("Keranjang");
            if (tvHeaderSubtitle != null) {
                if (empty) {
                    tvHeaderSubtitle.setVisibility(View.GONE);
                } else {
                    tvHeaderSubtitle.setText(formatCartCountLabel(state));
                    tvHeaderSubtitle.setVisibility(View.VISIBLE);
                }
            }
            tvEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
            panelStageTabs.setVisibility(empty ? View.GONE : View.VISIBLE);
            panelStageReview.setVisibility(!empty && !onPayStage ? View.VISIBLE : View.GONE);
            panelStagePay.setVisibility(!empty && onPayStage ? View.VISIBLE : View.GONE);
            btnClear.setVisibility(empty ? View.INVISIBLE : View.VISIBLE);

            int activeBg = requireContext().getColor(R.color.dokan_primary);
            int activeFg = requireContext().getColor(R.color.dokan_on_primary);
            int inactiveFg = requireContext().getColor(R.color.dokan_muted_on_soft);
            btnStageReview.setText("1. Tinjau (" + state.getTotalQty() + ")");
            if (onPayStage) {
                btnStagePay.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                btnStagePay.setTextColor(activeFg);
                btnStageReview.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                btnStageReview.setTextColor(inactiveFg);
            } else {
                btnStageReview.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                btnStageReview.setTextColor(activeFg);
                btnStagePay.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                btnStagePay.setTextColor(inactiveFg);
            }

            tvSubtotal.setText(CurrencyFormatter.formatRupiah(state.getSubtotal()));
            tvDiscount.setText(state.orderDiscount > 0L
                    ? ("-" + CurrencyFormatter.formatRupiah(state.orderDiscount))
                    : "Rp0");
            tvTotal.setText(CurrencyFormatter.formatRupiah(state.getTotalAmount()));
            tvPayStageItemCount.setText("Total belanja · " + formatCartCountLabel(state));
            tvPayStageTotal.setText(CurrencyFormatter.formatRupiah(state.getTotalAmount()));
            tvQrisAmountHint.setText("Tagihan: " + CurrencyFormatter.formatRupiah(state.getTotalAmount()));

            if (!empty) {
                renderSmartCashChips(state.getTotalAmount());
            }

            String currentRaw = etOrderDiscount.getText() != null ? etOrderDiscount.getText().toString().trim() : "";
            Long currentParsed = CurrencyFormatter.parseRupiah(currentRaw);
            long shownDisc = currentParsed == null ? -1L : currentParsed;
            if (shownDisc != state.orderDiscount && (!etOrderDiscount.hasFocus() || shownDisc > state.orderDiscount)) {
                updatingProgrammatically = true;
                String synced = String.valueOf(state.orderDiscount);
                etOrderDiscount.setText(synced);
                if (etOrderDiscount.hasFocus()) {
                    etOrderDiscount.setSelection(synced.length());
                }
                updatingProgrammatically = false;
            }
            if (PosConstants.PaymentMethod.QRIS.equals(selectedMethod)) {
                bindQrisStaticImage();
            }
            btnCheckout.setEnabled(!empty && !viewModel.isCheckoutInFlight());
            updateChangePreview(state);
        }

        private void updateChangePreview(@NonNull CartState state) {
            long total = state.getTotalAmount();
            Long parsed = CurrencyFormatter.parseRupiah(
                    etPaidAmount.getText() != null ? etPaidAmount.getText().toString() : "");
            long paid = parsed == null ? 0L : parsed;
            if (paid >= total) {
                tvChangePreview.setText("Kembalian: " + CurrencyFormatter.formatRupiah(paid - total));
                tvChangePreview.setBackgroundResource(R.drawable.bg_badge_success);
                tvChangePreview.setTextColor(requireContext().getColor(R.color.dokan_success));
            } else {
                tvChangePreview.setText("Kurang bayar: " + CurrencyFormatter.formatRupiah(total - paid));
                tvChangePreview.setBackgroundResource(R.drawable.bg_badge_danger);
                tvChangePreview.setTextColor(requireContext().getColor(R.color.dokan_danger_on_bg));
            }
        }

        private void submitCheckout() {
            StoreEntity store = viewModel.getStoreValue();
            UserEntity user = viewModel.getUserValue();
            CartState state = viewModel.getCartValue();
            if (store == null || user == null || state.isEmpty()) return;
            if (!viewModel.tryBeginCheckout()) return;

            Long parsedPaid = CurrencyFormatter.parseRupiah(
                    etPaidAmount.getText() != null ? etPaidAmount.getText().toString() : "");
            long paidAmount = PosConstants.PaymentMethod.TUNAI.equals(selectedMethod)
                    ? (parsedPaid == null ? 0L : parsedPaid)
                    : state.getTotalAmount();
            String custName = etKasbonName.getText() != null ? etKasbonName.getText().toString().trim() : null;
            String custPhone = etKasbonPhone.getText() != null ? etKasbonPhone.getText().toString().trim() : null;
            String custAddr = etKasbonAddress.getText() != null ? etKasbonAddress.getText().toString().trim() : null;

            btnCheckout.setEnabled(false);
            CheckoutRepository.CheckoutRequest req = new CheckoutRepository.CheckoutRequest(
                    store.storeId,
                    user.userId,
                    user.role,
                    state.items,
                    selectedMethod,
                    state.orderDiscount,
                    paidAmount,
                    custName,
                    custPhone,
                    custAddr);

            viewModel.runIo(() -> {
                try {
                    CheckoutRepository.CheckoutReceipt receipt = viewModel.getCheckoutRepo().processCheckout(req);
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                            "Checkout sukses " + receipt.transaction.invoiceNo + " (" + selectedMethod + ")", false);
                    viewModel.clearCart();
                    viewModel.notifyDataChanged();
                    viewModel.endCheckout();
                    mainHandler.post(() -> {
                        if (!isAdded() || getView() == null) return;
                        btnCheckout.setEnabled(true);
                        etPaidAmount.setText("");
                        etKasbonName.setText("");
                        etKasbonPhone.setText("");
                        etKasbonAddress.setText("");
                        onPayStage = false;
                        lastSmartCashTotal = -1L;
                        selectedScannerKey = null;
                        if (tvScannerModeFeedback != null) tvScannerModeFeedback.setVisibility(View.GONE);
                        if (onSuccessDismiss != null) onSuccessDismiss.run();
                        showCheckoutSuccessDialog(receipt);
                    });
                } catch (Exception e) {
                    viewModel.endCheckout();
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ASYNC, "Checkout gagal: " + e.getMessage(), true);
                    mainHandler.post(() -> {
                        if (!isAdded() || getView() == null) return;
                        btnCheckout.setEnabled(true);
                        Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        }
    }

    private abstract static class SimpleWatcher implements TextWatcher {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
    }
}
