package com.nata.pos.demo.ui.kasir;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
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
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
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
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;
import com.nata.pos.demo.ui.common.KasaUiHelper;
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
 * Modul 2 (#03-#09): Kasir Utama, Scanner, Checkout Bottom Sheet & Memo Receipt Bottom Sheet Dokan.
 * - Segmented Toggle cepat Penjualan Tunai | Catat Kasbon
 * - Pencarian FTS4 + Filter Kategori Pill + Daftar Produk Thumbnail Pastel + Stepper Inline
 * - Sticky Cart Bar -> Checkout BottomSheet (Tunai, Transfer, QRIS Statis Offline, Kasbon)
 * - Memo & Receipt BottomSheet dengan toggle Nota WhatsApp | Struk Thermal
 */
public class KasirFragment extends Fragment {
    private static final String CATEGORY_ALL = "Semua";

    private PosAppViewModel viewModel;

    @Nullable private MaterialButton btnModeTunai;
    @Nullable private MaterialButton btnModeKasbon;
    private View panelQuickRail;
    private LinearLayout containerQuickRail;
    private TextInputEditText etSearch;
    private ChipGroup chipGroupCategories;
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
    @Nullable private BottomSheetDialog activeScannerSheet;
    @Nullable private BottomSheetDialog activeReceiptSheet;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicLong loadProductsSeq = new AtomicLong(0L);
    private final Runnable searchDebounceRunnable = this::loadProducts;
    private int lastObservedDataVersion = -1;

    private String defaultCheckoutMethod = PosConstants.PaymentMethod.TUNAI;
    private String currentSearchQuery = "";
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

        btnModeTunai = view.findViewById(R.id.btnKasirModeTunai);
        btnModeKasbon = view.findViewById(R.id.btnKasirModeKasbon);
        panelQuickRail = view.findViewById(R.id.panelKasirQuickRail);
        containerQuickRail = view.findViewById(R.id.containerKasirQuickRail);
        etSearch = view.findViewById(R.id.etKasirSearch);
        chipGroupCategories = view.findViewById(R.id.chipGroupKasirCategories);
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
        });
        rvProducts.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvProducts.setAdapter(productAdapter);

        etSearch.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                currentSearchQuery = s != null ? s.toString().trim() : "";
                mainHandler.removeCallbacks(searchDebounceRunnable);
                mainHandler.postDelayed(searchDebounceRunnable, 180L);
            }
        });
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH && !currentSearchQuery.isEmpty()) {
                tryBarcodeScan(currentSearchQuery, true, null);
                return true;
            }
            return false;
        });

        view.findViewById(R.id.btnKasirBarcodeQuick).setOnClickListener(v -> showBarcodeScannerDialog());

        View tabletPane = view.findViewById(R.id.tabletCartPane);
        if (tabletPane != null) {
            tabletCartHolder = new CartPanelHolder(tabletPane, null, false, defaultCheckoutMethod);
        } else {
            stickyCartBar = view.findViewById(R.id.stickyCartBar);
            tvStickyCartCount = view.findViewById(R.id.tvStickyCartCount);
            tvStickyCartTotal = view.findViewById(R.id.tvStickyCartTotal);
            btnOpenCartSheet = view.findViewById(R.id.btnOpenCartSheet);
            View btnReview = view.findViewById(R.id.btnOpenCartReview);
            if (btnReview != null) btnReview.setOnClickListener(v -> openPhoneCartBottomSheet(false));
            if (btnOpenCartSheet != null) btnOpenCartSheet.setOnClickListener(v -> openPhoneCartBottomSheet(true));
        }

        renderKasirModeToggle();
        Integer initVer = viewModel.getDataVersion().getValue();
        lastObservedDataVersion = initVer != null ? initVer : 0;
        viewModel.getCartState().observe(getViewLifecycleOwner(), this::renderCartState);
        viewModel.getDataVersion().observe(getViewLifecycleOwner(), v -> {
            int ver = v != null ? v : 0;
            if (ver == lastObservedDataVersion) return;
            lastObservedDataVersion = ver;
            loadProducts();
        });

        loadProducts();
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
            int inactiveFg = requireContext().getColor(R.color.dokan_muted_on_soft);
            if (isKasbon) {
                btnModeKasbon.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                btnModeKasbon.setTextColor(activeFg);
                btnModeTunai.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                btnModeTunai.setTextColor(inactiveFg);
            } else {
                btnModeTunai.setBackgroundTintList(ColorStateList.valueOf(activeBg));
                btnModeTunai.setTextColor(activeFg);
                btnModeKasbon.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                btnModeKasbon.setTextColor(inactiveFg);
            }
        }
        if (btnOpenCartSheet != null) {
            btnOpenCartSheet.setText(isKasbon ? "Catat Kasbon" : "Checkout");
        }
    }

    private void loadProducts() {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;
        final long seq = loadProductsSeq.incrementAndGet();
        final String query = currentSearchQuery;
        final String cat = selectedCategory;
        if (progressLoading != null && productAdapter.getItemCount() == 0) {
            progressLoading.setVisibility(View.VISIBLE);
        }

        viewModel.runIo(() -> {
            List<ProductWithUnits> allActive = viewModel.getDatabase().productDao()
                    .searchProductsWithUnitsFts(store.storeId, "", 250);
            int reconciledItems = viewModel.reconcileCartWithCatalog(allActive);

            List<StockPriceLogEntity> recentSales = viewModel.getDatabase().stockLogDao()
                    .getRecentByAction(store.storeId, PosConstants.StockActionType.SALE, 60);
            Map<String, Integer> saleFreq = new HashMap<>();
            for (StockPriceLogEntity log : recentSales) {
                if (log.productId != null) {
                    int prev = saleFreq.getOrDefault(log.productId, 0);
                    saleFreq.put(log.productId, prev + Math.max(1, Math.abs(log.stockDelta)));
                }
            }
            List<ProductWithUnits> quickTop = new ArrayList<>();
            for (ProductWithUnits pw : allActive) {
                if (pw.product.stockQty > 0 && pw.getBaseUnitEntry() != null) {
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
                    : viewModel.getDatabase().productDao().searchProductsWithUnitsFts(store.storeId, query, 100);

            // Aturan Keras: stok 0 tersembunyi di daftar cepat Kasir, muncul saat dicari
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
                if (!catList.equals(lastCategories) || categoryReset) {
                    lastCategories = catList;
                    renderCategoryChips(catList);
                }
                renderQuickRail(query.isEmpty() ? finalQuickTop : new ArrayList<>());

                if (reconciledItems > 0) {
                    Toast.makeText(requireContext(),
                            "Keranjang diselaraskan dengan pembaruan stok/harga terbaru.",
                            Toast.LENGTH_SHORT).show();
                }
                productAdapter.submitList(filtered);
                productAdapter.updateCartState(viewModel.getCartValue());
                boolean isEmpty = filtered.isEmpty();
                if (panelEmpty != null) {
                    panelEmpty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
                } else {
                    tvEmpty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
                }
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
            tile.setMinimumHeight((int) (58 * d));
            tile.setRadius(12f * d);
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
            inner.setPadding(pad, (int) (8 * d), pad, (int) (8 * d));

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
            tvPrice.setTextColor(requireContext().getColor(R.color.dokan_primary));

            TextView tvPlus = new TextView(requireContext());
            tvPlus.setLayoutParams(new LinearLayout.LayoutParams((int) (24 * d), (int) (24 * d)));
            tvPlus.setGravity(Gravity.CENTER);
            GradientDrawable plusBg = new GradientDrawable();
            plusBg.setCornerRadius(6f * d);
            plusBg.setColor(requireContext().getColor(R.color.dokan_primary_soft));
            tvPlus.setBackground(plusBg);
            tvPlus.setText("+");
            tvPlus.setTextSize(13f);
            tvPlus.setTypeface(null, Typeface.BOLD);
            tvPlus.setTextColor(requireContext().getColor(R.color.dokan_primary));

            foot.addView(tvPrice);
            foot.addView(tvPlus);
            inner.addView(tvName);
            inner.addView(foot);
            tile.addView(inner);

            tile.setOnClickListener(v -> addUnitToCart(pw.product, base));
            containerQuickRail.addView(tile);
        }
    }

    private void renderCategoryChips(@NonNull List<String> categories) {
        chipGroupCategories.removeAllViews();
        for (String c : categories) {
            Chip chip = KasaUiHelper.createFilterChip(requireContext(), c, c.equals(selectedCategory));
            chip.setOnClickListener(v -> {
                selectedCategory = c;
                loadProducts();
            });
            chipGroupCategories.addView(chip);
        }
    }

    /** Pemicu scan barcode dari ikon header MainActivity. */
    public void openBarcodeScannerFromHeader() {
        showBarcodeScannerDialog();
    }

    /** Scan Barcode Viewfinder Datar dengan jeda anti-dobel-scan 2 detik (FR-05). */
    private void showBarcodeScannerDialog() {
        if (!isAdded()) return;
        if (activeScannerSheet != null && activeScannerSheet.isShowing()) return;
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        activeScannerSheet = dialog;
        View v = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_barcode_scanner, null, false);
        dialog.setContentView(v);

        TextView tvStatus = v.findViewById(R.id.tvScannerStatus);
        EditText etBarcode = v.findViewById(R.id.etScannerBarcode);
        TextView tvLiveCount = v.findViewById(R.id.tvScannerCartCount);
        TextView tvLiveTotal = v.findViewById(R.id.tvScannerCartTotal);
        MaterialButton btnFlash = v.findViewById(R.id.btnScannerFlash);
        final boolean[] flashOn = {false};

        Runnable syncLiveCart = () -> {
            CartState s = viewModel.getCartValue();
            tvLiveCount.setText("Keranjang Live: " + s.getTotalQty() + " item");
            tvLiveTotal.setText(CurrencyFormatter.formatRupiah(s.getTotalAmount()));
        };
        syncLiveCart.run();

        btnFlash.setOnClickListener(btn -> {
            flashOn[0] = !flashOn[0];
            btnFlash.setText(flashOn[0] ? "Flash ON" : "Flash");
            Toast.makeText(requireContext(),
                    flashOn[0] ? "Mode Flash Scanner diaktifkan." : "Flash dimatikan.",
                    Toast.LENGTH_SHORT).show();
        });

        Runnable performScan = () -> {
            String code = etBarcode.getText().toString().trim();
            if (code.isEmpty()) return;
            etBarcode.setText("");
            tryBarcodeScan(code, false, msg -> {
                tvStatus.setText(msg);
                syncLiveCart.run();
            });
        };

        v.findViewById(R.id.btnScannerSubmit).setOnClickListener(btn -> performScan.run());
        etBarcode.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                performScan.run();
                return true;
            }
            return false;
        });

        v.findViewById(R.id.btnScannerProceedCheckout).setOnClickListener(btn -> {
            if (viewModel.getCartValue().isEmpty()) {
                Toast.makeText(requireContext(),
                        "Keranjang masih kosong. Scan barang terlebih dahulu.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            dialog.dismiss();
            if (tabletCartHolder == null) {
                openPhoneCartBottomSheet(true);
            } else {
                tabletCartHolder.setStage(true);
            }
        });

        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).setDarkStatusBar(true);
        }
        dialog.setOnDismissListener(d -> {
            if (activeScannerSheet == dialog) activeScannerSheet = null;
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).setDarkStatusBar(false);
            }
        });
        dialog.show();
    }

    private interface ScanFeedback {
        void onResult(@NonNull String message);
    }

    private void tryBarcodeScan(
            @NonNull String rawBarcode,
            boolean silentIfNotFound,
            @Nullable ScanFeedback callback) {
        StoreEntity store = viewModel.getStoreValue();
        if (store == null) return;
        if (!viewModel.getBarcodeDebouncer().shouldAccept(rawBarcode)) {
            String msg = "Barcode identik ditahan (jeda anti-ganda 2 detik).";
            if (callback != null) callback.onResult(msg);
            else Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
            return;
        }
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
                        String msg = "Barcode \"" + rawBarcode + "\" tidak ditemukan.";
                        if (callback != null) callback.onResult(msg);
                        else Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
                CartMutationResult res = viewModel.addToCart(pw.product, pw.getBaseUnitEntry(), 1);
                String msg = res.success
                        ? "Ditambahkan: +1 " + pw.product.name + " (" + pw.getBaseUnitEntry().unitName + ")"
                        : (res.errorMessage != null ? res.errorMessage : "Gagal menambahkan item.");
                if (callback != null) callback.onResult(msg);
                else Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void addUnitToCart(@NonNull ProductEntity product, @NonNull ProductUnitEntity unit) {
        CartMutationResult res = viewModel.addToCart(product, unit, 1);
        if (!res.success && res.errorMessage != null) {
            Toast.makeText(requireContext(), res.errorMessage, Toast.LENGTH_SHORT).show();
        }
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

    private void renderCartState(@Nullable CartState state) {
        if (state == null) return;
        productAdapter.updateCartState(state);

        if (stickyCartBar != null && tvStickyCartCount != null && tvStickyCartTotal != null) {
            boolean showBar = !state.isEmpty();
            stickyCartBar.setVisibility(showBar ? View.VISIBLE : View.GONE);
            tvStickyCartCount.setText(state.getTotalQty() + " item · Ketuk untuk tinjau");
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

    /** #09: Memo & Receipt Bottom Sheet Dokan dengan toggle Nota WhatsApp | Struk Thermal. */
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
        tvMeta.setText("Struk " + receipt.store.paperSize + "mm · ESC/POS siap cetak (" + escPos.length + " bytes)");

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

        dialogView.findViewById(R.id.btnReceiptPrint).setOnClickListener(v -> {
            KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                    "Cetak ESC/POS " + receipt.store.paperSize + "mm (" + escPos.length + " B): " + receipt.transaction.invoiceNo, false);
            Toast.makeText(requireContext(),
                    "Payload ESC/POS " + receipt.store.paperSize + "mm (" + escPos.length
                            + " bytes) siap dikirim ke printer Bluetooth tersimpan.",
                    Toast.LENGTH_LONG).show();
        });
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
        super.onDestroyView();
        mainHandler.removeCallbacks(searchDebounceRunnable);
        if (activeCartSheet != null && activeCartSheet.isShowing()) {
            activeCartSheet.dismiss();
        }
        if (activeScannerSheet != null && activeScannerSheet.isShowing()) {
            activeScannerSheet.dismiss();
        }
        if (activeReceiptSheet != null && activeReceiptSheet.isShowing()) {
            activeReceiptSheet.dismiss();
        }
        tabletCartHolder = null;
        sheetCartHolder = null;
        activeCartSheet = null;
        activeScannerSheet = null;
        activeReceiptSheet = null;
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

    /** Pengikat panel Cart & Checkout Bottom Sheet (Ponsel) & Panel Live (Tablet). */
    private final class CartPanelHolder {
        private final TextView tvHeaderTitle;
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
            int primary = requireContext().getColor(R.color.dokan_primary);
            int panel = requireContext().getColor(R.color.dokan_panel);
            int border = requireContext().getColor(R.color.dokan_border);
            int ink = requireContext().getColor(R.color.dokan_text);
            int muted = requireContext().getColor(R.color.dokan_muted);

            card.setCardBackgroundColor(active ? activeBg : panel);
            card.setStrokeColor(active ? primary : border);
            card.setStrokeWidth((int) ((active ? 1.5f : 1f) * d));
            iv.setColorFilter(active ? primary : muted);
            tv.setTextColor(active ? primary : ink);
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

            tvHeaderTitle.setText(empty ? "Keranjang & Checkout" : "Keranjang (" + state.getTotalQty() + " item)");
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
            tvDiscount.setText("-" + CurrencyFormatter.formatRupiah(state.orderDiscount));
            tvTotal.setText(CurrencyFormatter.formatRupiah(state.getTotalAmount()));
            tvPayStageItemCount.setText(state.getTotalQty() + " item · Total bayar");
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
                    // Bersihkan keranjang & beri sinyal data berubah segera pasca commit (tahan rotasi/detach)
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
