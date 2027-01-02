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

import com.google.android.material.bottomsheet.BottomSheetBehavior;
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
import com.nata.pos.core.util.UnitConverter;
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
 * - 1 tombol kamera barcode + 2 tampilan seragam (Daftar & Grid)
 * - Floating BottomSheet pilih takaran/satuan untuk barang curah (1/4, 1/2, 1 Kg) dan multi-satuan
 * - Checkout 1-langkah (daftar item, diskon, dan metode bayar dalam 1 halaman dengan tombol Bayar sticky)
 * - Dukungan scanner barcode eksternal USB/Bluetooth via Enter di kolom pencarian
 */
public class KasirFragment extends Fragment {
    private static final String CATEGORY_ALL = "Semua";
    private static final String PREF_KEY_VIEW_MODE_PREFIX = "kasir_view_mode_";
    private static final String STATE_SEARCH_QUERY = "state_kasir_search";
    private static final String STATE_CATEGORY = "state_kasir_category";
    private static final String STATE_METHOD = "state_kasir_method";
    private static final String STATE_VIEW_MODE = "state_kasir_view_mode";

    private enum CatalogViewMode {
        LIST,
        GRID
    }

    private PosAppViewModel viewModel;
    private final ReceiptPrinter printer = new ReceiptPrinter(this);

    private EditText etSearch;
    private LinearLayout containerCategoryTabs;
    private ImageButton btnViewModeList;
    private ImageButton btnViewModeGrid;

    @Nullable private MaterialButton btnModeTunai;
    @Nullable private MaterialButton btnModeKasbon;
    private View panelQuickRail;
    private LinearLayout containerQuickRail;
    private RecyclerView rvProducts;
    private View progressLoading;
    private View panelEmpty;
    private TextView tvEmpty;
    private MaterialButton btnEmptyAction;

    private KasirProductAdapter productAdapter;

    // Sticky Cart Bar Ponsel
    @Nullable private View stickyCartBar;
    @Nullable private TextView tvStickyCartCount;
    @Nullable private TextView tvStickyCartTotal;
    @Nullable private TextView btnOpenCartSheet;

    // Panel Checkout (Tablet kanan / BottomSheet Ponsel)
    @Nullable private CartPanelHolder tabletCartHolder;
    @Nullable private CartPanelHolder sheetCartHolder;
    @Nullable private BottomSheetDialog activeCartSheet;
    @Nullable private BottomSheetDialog activeUnitPickerSheet;
    @Nullable private Runnable activeUnitPickerRefresher;
    @Nullable private BottomSheetDialog activeReceiptSheet;
    @Nullable private Dialog activeConfirmDialog;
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
    private final Runnable searchDebounceRunnable = this::loadProducts;
    private int lastObservedDataVersion = -1;

    private CatalogViewMode viewMode = CatalogViewMode.LIST;
    private String defaultCheckoutMethod = PosConstants.PaymentMethod.TUNAI;
    private String currentSearchQuery = "";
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
            viewMode = parseViewMode(savedInstanceState.getString(STATE_VIEW_MODE, null));
        } else {
            viewMode = loadSavedViewMode();
        }

        etSearch = view.findViewById(R.id.etKasirSearch);
        containerCategoryTabs = view.findViewById(R.id.containerKasirCategoryTabs);
        btnViewModeList = view.findViewById(R.id.btnViewModeList);
        btnViewModeGrid = view.findViewById(R.id.btnViewModeGrid);

        btnModeTunai = view.findViewById(R.id.btnKasirModeTunai);
        btnModeKasbon = view.findViewById(R.id.btnKasirModeKasbon);
        panelQuickRail = view.findViewById(R.id.panelKasirQuickRail);
        containerQuickRail = view.findViewById(R.id.containerKasirQuickRail);
        rvProducts = view.findViewById(R.id.rvKasirProducts);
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

        productAdapter = new KasirProductAdapter(new KasirProductAdapter.Listener() {
            @Override
            public void onSingleUnitAdd(@NonNull ProductWithUnits product, @NonNull ProductUnitEntity unit) {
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
            public void onMultiUnitPickerClicked(@NonNull ProductWithUnits product) {
                showUnitPickerSheet(product);
            }
        });
        rvProducts.setAdapter(productAdapter);
        rvProducts.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (viewMode == CatalogViewMode.GRID && (r - l) != (or - ol)) {
                updateGridLayoutManagerForWidth(r - l);
            }
        });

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
        // Tetap dukung scanner barcode eksternal USB/Bluetooth (HID) via Enter di kolom pencarian
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            boolean isSubmit = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                            && event.getAction() == KeyEvent.ACTION_DOWN);
            if (isSubmit && !currentSearchQuery.isEmpty()) {
                String query = currentSearchQuery;
                boolean looksLikeBarcode = looksLikeBarcodeInput(query) && productAdapter.getItemCount() == 0;
                tryBarcodeScan(query, !looksLikeBarcode, (msg, added) -> {
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
                    if (added) {
                        etSearch.setText("");
                    }
                });
                return true;
            }
            return false;
        });

        view.findViewById(R.id.btnKasirBarcodeQuick).setOnClickListener(v -> showBarcodeScannerDialog());

        View tabletPane = view.findViewById(R.id.tabletCartPane);
        if (tabletPane != null) {
            tabletCartHolder = new CartPanelHolder(tabletPane, null, defaultCheckoutMethod);
        } else {
            stickyCartBar = view.findViewById(R.id.stickyCartBar);
            tvStickyCartCount = view.findViewById(R.id.tvStickyCartCount);
            tvStickyCartTotal = view.findViewById(R.id.tvStickyCartTotal);
            btnOpenCartSheet = view.findViewById(R.id.btnOpenCartSheet);
            if (stickyCartBar != null) {
                stickyCartBar.setOnClickListener(v -> openPhoneCartBottomSheet());
            }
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
    }

    private static boolean looksLikeBarcodeInput(@NonNull String raw) {
        if (raw.length() < 4 || raw.contains(" ")) return false;
        if (!raw.matches("[0-9A-Za-z\\-_]+")) return false;
        int digits = 0;
        for (int i = 0; i < raw.length(); i++) {
            if (Character.isDigit(raw.charAt(i))) digits++;
        }
        return digits >= 4;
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
        return CatalogViewMode.LIST;
    }

    private void setCatalogViewMode(@NonNull CatalogViewMode next) {
        if (viewMode == next) return;
        viewMode = next;
        saveViewModePreference(next);
        applyCatalogViewModeUi();
        renderCartState(viewModel.getCartValue());
    }

    private void applyCatalogViewModeUi() {
        boolean isGrid = viewMode == CatalogViewMode.GRID;
        styleModeButton(btnViewModeList, !isGrid);
        styleModeButton(btnViewModeGrid, isGrid);

        productAdapter.setGridMode(isGrid);
        if (isGrid) {
            int measuredW = rvProducts.getWidth();
            if (measuredW > 0) {
                updateGridLayoutManagerForWidth(measuredW);
            } else {
                int fallbackSpan = MainActivity.isTabletDevice(requireContext()) ? 3 : 2;
                rvProducts.setLayoutManager(new GridLayoutManager(requireContext(), fallbackSpan));
                rvProducts.post(() -> {
                    if (isAdded() && viewMode == CatalogViewMode.GRID && rvProducts.getWidth() > 0) {
                        updateGridLayoutManagerForWidth(rvProducts.getWidth());
                    }
                });
            }
        } else {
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

        RecyclerView.LayoutManager lm = rvProducts.getLayoutManager();
        if (!(lm instanceof GridLayoutManager) || ((GridLayoutManager) lm).getSpanCount() != span) {
            rvProducts.setLayoutManager(new GridLayoutManager(requireContext(), span));
        }
    }

    private void styleModeButton(@NonNull ImageButton btn, boolean active) {
        if (active) {
            btn.setBackgroundResource(R.drawable.bg_kasa_stepper_pill);
            btn.setImageTintList(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_primary_on_soft)));
        } else {
            btn.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            btn.setImageTintList(ColorStateList.valueOf(requireContext().getColor(R.color.dokan_muted)));
        }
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
        if (progressLoading != null && productAdapter.getItemCount() == 0) {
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
                renderQuickRail(CATEGORY_ALL.equals(finalCat) ? finalQuickTop : new ArrayList<>());

                catalog = allActive;
                if (cached == null && viewModel.reconcileCartWithCatalog(allActive) > 0) {
                    Toast.makeText(requireContext(),
                            "Keranjang diselaraskan dengan pembaruan stok dan harga terbaru.",
                            Toast.LENGTH_SHORT).show();
                }
                productAdapter.submitList(filtered);
                productAdapter.updateCartState(viewModel.getCartValue());

                boolean isEmpty = filtered.isEmpty();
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
                    (int) (148 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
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
            if (pw.isBulkQuarterKg()) {
                ProductUnitEntity kgUnit = pw.findUnitByConversion(4);
                long kgPrice = kgUnit != null ? kgUnit.unitPrice : (pw.product.sellPrice * 4L);
                tvPrice.setText(CurrencyFormatter.formatRupiah(kgPrice) + "/Kg");
            } else {
                tvPrice.setText(CurrencyFormatter.formatRupiah(base.unitPrice));
            }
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
            tvPlus.setTextColor(requireContext().getColor(R.color.dokan_primary_on_soft));

            foot.addView(tvPrice);
            foot.addView(tvPlus);
            inner.addView(tvName);
            inner.addView(foot);
            tile.addView(inner);

            tile.setOnClickListener(v -> {
                if (pw.units.size() > 1) {
                    showUnitPickerSheet(pw);
                } else {
                    addUnitToCart(pw.product, base);
                }
            });
            containerQuickRail.addView(tile);
        }
    }

    /**
     * Floating BottomSheet untuk memilih takaran curah (1/4 kg, 1/2 kg, 1 Kg)
     * atau multi-satuan (Pcs, Pak, Dus) lengkap dengan stepper langsung (− / +).
     */
    private void showUnitPickerSheet(@NonNull ProductWithUnits item) {
        if (!isAdded()) return;
        if (activeUnitPickerSheet != null && activeUnitPickerSheet.isShowing()) {
            activeUnitPickerSheet.dismiss();
        }
        Context ctx = requireContext();
        float d = getResources().getDisplayMetrics().density;
        BottomSheetDialog sheet = new BottomSheetDialog(ctx, R.style.Theme_Dokan_BottomSheetDialog);
        View content = LayoutInflater.from(ctx).inflate(R.layout.dialog_unit_picker, null, false);
        sheet.setContentView(content);

        ImageView ivPhoto = content.findViewById(R.id.ivUnitPickerPhoto);
        TextView tvTitle = content.findViewById(R.id.tvUnitPickerTitle);
        TextView tvStock = content.findViewById(R.id.tvUnitPickerStock);
        TextView tvPrompt = content.findViewById(R.id.tvUnitPickerPrompt);
        LinearLayout containerRows = content.findViewById(R.id.containerUnitPickerRows);
        TextView tvSummary = content.findViewById(R.id.tvUnitPickerSummary);
        MaterialButton btnDone = content.findViewById(R.id.btnUnitPickerDone);

        final boolean isBulk = item.isBulkQuarterKg();
        tvTitle.setText(item.product.name);
        tvPrompt.setText(isBulk ? "Pilih takaran berat:" : "Pilih satuan jual:");

        if (item.product.photoPath != null && !item.product.photoPath.trim().isEmpty()) {
            ivPhoto.setVisibility(View.VISIBLE);
            StoreMediaHelper.bindProductPhotoAsync(ivPhoto, item.product.photoPath, 160, loaded -> {
                if (!loaded) ivPhoto.setVisibility(View.GONE);
            });
        } else {
            ivPhoto.setVisibility(View.GONE);
        }

        Typeface fontBold = ResourcesCompat.getFont(ctx, R.font.open_sans_bold);
        Typeface fontSemi = ResourcesCompat.getFont(ctx, R.font.open_sans_semibold);

        Runnable renderPickerRows = () -> {
            if (!isAdded()) return;
            CartState state = viewModel.getCartValue();
            int usedBase = state.baseUnitsInCartForProduct(item.product.productId);
            int availBase = Math.max(0, item.product.stockQty - usedBase);

            String availText = isBulk
                    ? UnitConverter.formatQuarterKgWeight(availBase)
                    : (availBase + " " + item.product.baseUnit.toLowerCase(Locale.ROOT));
            tvStock.setText("Stok tersedia: " + availText);

            containerRows.removeAllViews();
            int totalQtySelected = 0;
            long totalLinePrice = 0L;

            for (ProductUnitEntity u : item.units) {
                CartItem ci = state.findByKey(item.product.productId + "::" + u.unitId);
                if (ci != null) {
                    totalQtySelected += ci.qty;
                    totalLinePrice += ci.getLineSubtotal();
                }
                boolean canAdd = availBase >= u.conversionQty;
                boolean selected = ci != null && ci.qty > 0;

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight((int) (62 * d));
                row.setPadding((int) (14 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
                row.setBackgroundResource(selected
                        ? R.drawable.bg_kasa_unit_selected
                        : R.drawable.bg_kasa_unit_unselected);
                row.setAlpha((canAdd || selected) ? 1f : 0.45f);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = (int) (8 * d);
                row.setLayoutParams(rlp);

                LinearLayout left = new LinearLayout(ctx);
                left.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                leftLp.setMarginEnd((int) (10 * d));
                left.setLayoutParams(leftLp);

                String displayUnitName = (isBulk && u.conversionQty == 4
                        && "Kg".equalsIgnoreCase(u.unitName.trim()))
                        ? "1 Kg"
                        : u.unitName;

                TextView tvUnitName = new TextView(ctx);
                tvUnitName.setText(displayUnitName);
                tvUnitName.setTextSize(15f);
                tvUnitName.setTypeface(fontBold != null ? fontBold : Typeface.DEFAULT_BOLD);
                tvUnitName.setTextColor(ctx.getColor(R.color.dokan_text));
                left.addView(tvUnitName);

                StringBuilder priceSub = new StringBuilder(CurrencyFormatter.formatRupiah(u.unitPrice));
                if (!isBulk && u.conversionQty > 1) {
                    priceSub.append(" · Isi ")
                            .append(u.conversionQty)
                            .append(' ')
                            .append(item.product.baseUnit.toLowerCase(Locale.ROOT));
                }
                TextView tvUnitPrice = new TextView(ctx);
                tvUnitPrice.setText(priceSub.toString());
                tvUnitPrice.setTextSize(13f);
                tvUnitPrice.setFontFeatureSettings("tnum");
                tvUnitPrice.setTypeface(fontSemi != null ? fontSemi : Typeface.DEFAULT);
                tvUnitPrice.setTextColor(ctx.getColor(selected ? R.color.dokan_primary_on_soft : R.color.dokan_muted));
                LinearLayout.LayoutParams priceLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                priceLp.topMargin = (int) (2 * d);
                tvUnitPrice.setLayoutParams(priceLp);
                left.addView(tvUnitPrice);

                row.addView(left);

                if (selected) {
                    LinearLayout stepper = new LinearLayout(ctx);
                    stepper.setOrientation(LinearLayout.HORIZONTAL);
                    stepper.setGravity(Gravity.CENTER_VERTICAL);
                    stepper.setBackgroundResource(R.drawable.bg_kasa_stepper_pill);
                    stepper.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, (int) (44 * d)));

                    final String cartKey = ci.getKey();
                    TextView tvMinus = new TextView(ctx);
                    tvMinus.setLayoutParams(new LinearLayout.LayoutParams((int) (40 * d), (int) (44 * d)));
                    tvMinus.setGravity(Gravity.CENTER);
                    tvMinus.setText("−");
                    tvMinus.setTextSize(18f);
                    tvMinus.setTypeface(fontBold != null ? fontBold : Typeface.DEFAULT_BOLD);
                    tvMinus.setTextColor(ctx.getColor(R.color.dokan_primary_on_soft));
                    tvMinus.setContentDescription("Kurangi " + displayUnitName);
                    tvMinus.setOnClickListener(v -> {
                        CartItem live = viewModel.getCartValue().findByKey(cartKey);
                        if (live != null) {
                            CartMutationResult res = viewModel.updateCartQty(cartKey, live.qty - 1);
                            if (!res.success && res.errorMessage != null) {
                                Toast.makeText(ctx, res.errorMessage, Toast.LENGTH_SHORT).show();
                            }
                        }
                    });

                    TextView tvQty = new TextView(ctx);
                    tvQty.setLayoutParams(new LinearLayout.LayoutParams((int) (32 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
                    tvQty.setGravity(Gravity.CENTER);
                    tvQty.setText(String.valueOf(ci.qty));
                    tvQty.setTextSize(14f);
                    tvQty.setFontFeatureSettings("tnum");
                    tvQty.setTypeface(fontBold != null ? fontBold : Typeface.DEFAULT_BOLD);
                    tvQty.setTextColor(ctx.getColor(R.color.dokan_text));

                    TextView tvPlus = new TextView(ctx);
                    tvPlus.setLayoutParams(new LinearLayout.LayoutParams((int) (40 * d), (int) (44 * d)));
                    tvPlus.setGravity(Gravity.CENTER);
                    tvPlus.setText("+");
                    tvPlus.setTextSize(18f);
                    tvPlus.setTypeface(fontBold != null ? fontBold : Typeface.DEFAULT_BOLD);
                    tvPlus.setTextColor(ctx.getColor(R.color.dokan_primary_on_soft));
                    tvPlus.setContentDescription("Tambah " + displayUnitName);
                    tvPlus.setEnabled(canAdd);
                    tvPlus.setAlpha(canAdd ? 1f : 0.35f);
                    tvPlus.setOnClickListener(v -> addUnitToCart(item.product, u));

                    stepper.addView(tvMinus);
                    stepper.addView(tvQty);
                    stepper.addView(tvPlus);
                    row.addView(stepper);
                    row.setOnClickListener(canAdd ? (v -> addUnitToCart(item.product, u)) : null);
                } else {
                    TextView tvAdd = new TextView(ctx);
                    tvAdd.setLayoutParams(new LinearLayout.LayoutParams((int) (44 * d), (int) (44 * d)));
                    tvAdd.setGravity(Gravity.CENTER);
                    tvAdd.setBackgroundResource(R.drawable.bg_kasa_stepper_pill);
                    tvAdd.setText("+");
                    tvAdd.setTextSize(18f);
                    tvAdd.setTypeface(fontBold != null ? fontBold : Typeface.DEFAULT_BOLD);
                    tvAdd.setTextColor(ctx.getColor(R.color.dokan_primary_on_soft));
                    tvAdd.setContentDescription("Tambah " + displayUnitName);
                    tvAdd.setEnabled(canAdd);
                    tvAdd.setAlpha(canAdd ? 1f : 0.35f);
                    row.addView(tvAdd);
                    if (canAdd) {
                        View.OnClickListener addClick = v -> addUnitToCart(item.product, u);
                        row.setOnClickListener(addClick);
                        tvAdd.setOnClickListener(addClick);
                    }
                }

                containerRows.addView(row);
            }

            if (totalQtySelected > 0) {
                tvSummary.setText("Dipilih: " + totalQtySelected + " item · "
                        + CurrencyFormatter.formatRupiah(totalLinePrice));
                tvSummary.setTextColor(ctx.getColor(R.color.dokan_text));
            } else {
                tvSummary.setText(isBulk
                        ? "Ketuk takaran untuk menambah"
                        : "Ketuk satuan untuk menambah");
                tvSummary.setTextColor(ctx.getColor(R.color.dokan_muted));
            }
        };

        activeUnitPickerSheet = sheet;
        activeUnitPickerRefresher = renderPickerRows;
        sheet.setOnDismissListener(dialog -> {
            if (activeUnitPickerSheet == sheet) {
                activeUnitPickerSheet = null;
                activeUnitPickerRefresher = null;
            }
        });
        btnDone.setOnClickListener(v -> sheet.dismiss());

        renderPickerRows.run();
        sheet.show();
        BottomSheetBehavior<?> behavior = sheet.getBehavior();
        behavior.setSkipCollapsed(true);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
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
                if (tabletCartHolder == null) {
                    openPhoneCartBottomSheet();
                }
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
                    if (saved.units.size() > 1) {
                        Toast.makeText(requireContext(),
                                "\"" + saved.product.name + "\" tersimpan. Pilih takaran untuk masuk keranjang.",
                                Toast.LENGTH_SHORT).show();
                        showUnitPickerSheet(saved);
                    } else {
                        ProductUnitEntity base = saved.getBaseUnitEntry();
                        if (base != null) {
                            CartMutationResult res = viewModel.addToCart(saved.product, base, 1);
                            if (res.success) {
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
                    }
                },
                () -> {
                    if (activeQuickAddDialog == ref[0]) activeQuickAddDialog = null;
                });
        activeQuickAddDialog = ref[0];
    }

    private void addUnitToCart(@NonNull ProductEntity product, @NonNull ProductUnitEntity unit) {
        CartMutationResult res = viewModel.addToCart(product, unit, 1);
        if (!res.success && res.errorMessage != null) {
            Toast.makeText(requireContext(), res.errorMessage, Toast.LENGTH_SHORT).show();
        }
    }

    private void openPhoneCartBottomSheet() {
        if (!isAdded()) return;
        if (activeCartSheet != null && activeCartSheet.isShowing()) {
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        View content = LayoutInflater.from(requireContext()).inflate(R.layout.view_cart_panel, null, false);
        dialog.setContentView(content);
        activeCartSheet = dialog;
        sheetCartHolder = new CartPanelHolder(content, dialog::dismiss, defaultCheckoutMethod);
        sheetCartHolder.render(viewModel.getCartValue());
        dialog.setOnDismissListener(d -> {
            sheetCartHolder = null;
            activeCartSheet = null;
        });
        dialog.show();
        BottomSheetBehavior<?> behavior = dialog.getBehavior();
        behavior.setSkipCollapsed(true);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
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

        if (activeUnitPickerSheet != null && activeUnitPickerSheet.isShowing()
                && activeUnitPickerRefresher != null) {
            activeUnitPickerRefresher.run();
        }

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

    private void confirmClearCart() {
        if (!isAdded()) return;
        if (activeConfirmDialog != null && activeConfirmDialog.isShowing()) {
            activeConfirmDialog.dismiss();
        }
        activeConfirmDialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Kosongkan keranjang?")
                .setMessage("Hapus seluruh barang yang ada di keranjang saat ini?")
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Kosongkan", (d, w) -> viewModel.clearCart())
                .show();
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
        catalog = null;
        super.onDestroyView();
        mainHandler.removeCallbacks(searchDebounceRunnable);
        if (activeCartSheet != null && activeCartSheet.isShowing()) activeCartSheet.dismiss();
        if (activeUnitPickerSheet != null && activeUnitPickerSheet.isShowing()) activeUnitPickerSheet.dismiss();
        if (activeReceiptSheet != null && activeReceiptSheet.isShowing()) activeReceiptSheet.dismiss();
        if (activeConfirmDialog != null && activeConfirmDialog.isShowing()) activeConfirmDialog.dismiss();
        if (activeQuickAddDialog != null && activeQuickAddDialog.isShowing()) activeQuickAddDialog.dismiss();
        scanner.dismiss();
        tabletCartHolder = null;
        sheetCartHolder = null;
        activeCartSheet = null;
        activeUnitPickerSheet = null;
        activeUnitPickerRefresher = null;
        activeReceiptSheet = null;
        activeConfirmDialog = null;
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

    /** Pengikat panel Checkout 1-Langkah (Bottom Sheet Ponsel & Panel Live Tablet). */
    private final class CartPanelHolder {
        private final TextView tvHeaderTitle;
        @Nullable private final TextView tvHeaderSubtitle;
        private final TextView tvEmptyState;
        private final View panelCartContent;
        private final View panelStickyFooter;
        private final RecyclerView rvItems;
        private final TextInputEditText etOrderDiscount;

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

        private long lastSmartCashTotal = -1L;
        private long lastAutoPaidTotal = -1L;
        private String selectedMethod = PosConstants.PaymentMethod.TUNAI;
        private boolean updatingProgrammatically = false;

        CartPanelHolder(
                @NonNull View root,
                @Nullable Runnable onSuccessDismiss,
                @NonNull String initialMethod) {
            this.onSuccessDismiss = onSuccessDismiss;
            View dragHandle = root.findViewById(R.id.cartDragHandle);
            if (dragHandle != null && onSuccessDismiss == null) {
                dragHandle.setVisibility(View.GONE);
            }
            tvHeaderTitle = root.findViewById(R.id.tvCartHeaderTitle);
            tvHeaderSubtitle = root.findViewById(R.id.tvCartHeaderSubtitle);
            tvEmptyState = root.findViewById(R.id.tvCartEmptyState);
            panelCartContent = root.findViewById(R.id.panelCartContent);
            panelStickyFooter = root.findViewById(R.id.panelCartStickyFooter);

            rvItems = root.findViewById(R.id.rvCartItems);
            etOrderDiscount = root.findViewById(R.id.etOrderDiscount);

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

            btnClear.setOnClickListener(v -> confirmClearCart());

            cardPayTunai.setOnClickListener(v -> selectMethod(PosConstants.PaymentMethod.TUNAI));
            cardPayTransfer.setOnClickListener(v -> selectMethod(PosConstants.PaymentMethod.TRANSFER));
            cardPayQris.setOnClickListener(v -> selectMethod(PosConstants.PaymentMethod.QRIS));
            cardPayKasbon.setOnClickListener(v -> selectMethod(PosConstants.PaymentMethod.KASBON));

            etOrderDiscount.addTextChangedListener(new SimpleWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    if (updatingProgrammatically) return;
                    String raw = s != null ? s.toString().trim() : "";
                    Long val = raw.isEmpty() ? 0L : CurrencyFormatter.parseRupiah(raw);
                    long disc = val == null ? 0L : Math.max(0L, val);
                    long subtotal = viewModel.getCartValue().getSubtotal();
                    if (disc > subtotal) {
                        disc = subtotal;
                        updatingProgrammatically = true;
                        String clampedText = disc > 0L ? String.valueOf(disc) : "";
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
                    if (updatingProgrammatically) return;
                    updateChangePreview(viewModel.getCartValue());
                }
            });

            btnCheckout.setOnClickListener(v -> submitCheckout());
            selectMethod(initialMethod);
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
            CartState state = viewModel.getCartValue();
            updateCheckoutCtaText(state.getTotalAmount());
            updateChangePreview(state);
        }

        private void updateCheckoutCtaText(long total) {
            String formatted = CurrencyFormatter.formatRupiah(total);
            if (PosConstants.PaymentMethod.KASBON.equals(selectedMethod)) {
                btnCheckout.setText("Catat Kasbon · " + formatted);
            } else {
                btnCheckout.setText("Bayar · " + formatted);
            }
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
                chip.setOnClickListener(v -> {
                    etPaidAmount.setText(String.valueOf(amt));
                    etPaidAmount.setSelection(etPaidAmount.getText() != null ? etPaidAmount.getText().length() : 0);
                });
                chipGroupSmartCash.addView(chip);
            }
        }

        void render(@NonNull CartState state) {
            adapter.submitList(state.items);
            boolean empty = state.isEmpty();

            tvHeaderTitle.setText("Keranjang & Bayar");
            if (tvHeaderSubtitle != null) {
                if (empty) {
                    tvHeaderSubtitle.setVisibility(View.GONE);
                } else {
                    tvHeaderSubtitle.setText(formatCartCountLabel(state));
                    tvHeaderSubtitle.setVisibility(View.VISIBLE);
                }
            }
            tvEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
            panelCartContent.setVisibility(empty ? View.GONE : View.VISIBLE);
            panelStickyFooter.setVisibility(empty ? View.GONE : View.VISIBLE);
            btnClear.setVisibility(empty ? View.INVISIBLE : View.VISIBLE);

            long total = state.getTotalAmount();
            tvSubtotal.setText(CurrencyFormatter.formatRupiah(state.getSubtotal()));
            tvDiscount.setText(state.orderDiscount > 0L
                    ? ("-" + CurrencyFormatter.formatRupiah(state.orderDiscount))
                    : "Rp0");
            tvTotal.setText(CurrencyFormatter.formatRupiah(total));
            tvQrisAmountHint.setText("Tagihan: " + CurrencyFormatter.formatRupiah(total));
            updateCheckoutCtaText(total);

            if (empty) {
                lastSmartCashTotal = -1L;
                lastAutoPaidTotal = -1L;
                updatingProgrammatically = true;
                etPaidAmount.setText("");
                etOrderDiscount.setText("");
                updatingProgrammatically = false;
            } else {
                renderSmartCashChips(total);
                syncPaidAmountWithTotal(total);
            }

            // Jangan isi angka "0" ke etOrderDiscount; biarkan kosong agar langsung bisa mengetik nominal
            String currentRaw = etOrderDiscount.getText() != null ? etOrderDiscount.getText().toString().trim() : "";
            Long currentParsed = currentRaw.isEmpty() ? 0L : CurrencyFormatter.parseRupiah(currentRaw);
            long shownDisc = currentParsed == null ? -1L : currentParsed;
            if (!empty && shownDisc != state.orderDiscount
                    && (!etOrderDiscount.hasFocus() || shownDisc > state.orderDiscount)) {
                updatingProgrammatically = true;
                String synced = state.orderDiscount > 0L ? String.valueOf(state.orderDiscount) : "";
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

        private void syncPaidAmountWithTotal(long total) {
            if (etPaidAmount.hasFocus()) return;
            String raw = etPaidAmount.getText() != null ? etPaidAmount.getText().toString().trim() : "";
            Long cur = raw.isEmpty() ? null : CurrencyFormatter.parseRupiah(raw);
            if (cur == null || cur == lastAutoPaidTotal || cur < total) {
                updatingProgrammatically = true;
                etPaidAmount.setText(String.valueOf(total));
                lastAutoPaidTotal = total;
                updatingProgrammatically = false;
            }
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
                        updatingProgrammatically = true;
                        etPaidAmount.setText("");
                        etOrderDiscount.setText("");
                        updatingProgrammatically = false;
                        etKasbonName.setText("");
                        etKasbonPhone.setText("");
                        etKasbonAddress.setText("");
                        lastSmartCashTotal = -1L;
                        lastAutoPaidTotal = -1L;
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
