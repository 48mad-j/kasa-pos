package com.nata.pos.demo;

import android.app.Application;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nata.pos.core.data.local.PosDatabase;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.data.repository.AuthRepository;
import com.nata.pos.core.data.repository.CheckoutRepository;
import com.nata.pos.core.data.repository.InventoryRepository;
import com.nata.pos.core.data.repository.TransactionRepository;
import com.nata.pos.core.domain.AppTab;
import com.nata.pos.core.domain.BarcodeDebouncer;
import com.nata.pos.core.domain.CartManager;
import com.nata.pos.core.domain.CartMutationResult;
import com.nata.pos.core.domain.CartState;
import com.nata.pos.core.service.LocalBackupService;
import com.nata.pos.core.service.ProfitLossReportService;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared ViewModel untuk seluruh aplikasi POS Java:
 * mengelola sesi aktif ({@code StoreEntity}, {@code UserEntity}), RBAC navigasi,
 * state keranjang ({@code CartManager}), {@code BarcodeDebouncer}, serta {@code ExecutorService}
 * tunggal agar tidak pernah ada kueri SQLite/Room di Main UI Thread.
 */
public class PosAppViewModel extends AndroidViewModel {

    public enum ScreenRoute {
        LOADING,
        SETUP,
        PIN_LOGIN,
        MAIN
    }

    /** Batas aman ukuran berkas JSON/CSV yang dibaca ke memori (15 MB) untuk mencegah OOM. */
    public static final int MAX_IMPORT_FILE_BYTES = 15 * 1024 * 1024;

    private final ExecutorService ioExecutor = Executors.newFixedThreadPool(3);
    private final PosDatabase database;
    private final AuthRepository authRepo;
    private final InventoryRepository inventoryRepo;
    private final CheckoutRepository checkoutRepo;
    private final TransactionRepository transactionRepo;
    private final ProfitLossReportService reportService;
    private final LocalBackupService backupService;

    private final CartManager cartManager = new CartManager();
    private final BarcodeDebouncer barcodeDebouncer = new BarcodeDebouncer();
    private final AtomicInteger dataVersionCounter = new AtomicInteger(0);
    private final AtomicBoolean checkoutInFlight = new AtomicBoolean(false);
    private final AtomicBoolean splashCompleted = new AtomicBoolean(false);

    @Nullable private volatile String pendingExportJson;
    @Nullable private volatile String pendingMediaTarget;

    private final MutableLiveData<ScreenRoute> screenRoute = new MutableLiveData<>(ScreenRoute.LOADING);
    private final MutableLiveData<StoreEntity> currentStore = new MutableLiveData<>(null);
    private final MutableLiveData<UserEntity> currentUser = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> appLockEnabled = new MutableLiveData<>(true);
    private final MutableLiveData<AppTab> selectedTab = new MutableLiveData<>(AppTab.KASIR);
    private final MutableLiveData<CartState> cartState = new MutableLiveData<>(cartManager.getState());
    private final MutableLiveData<Integer> dataVersion = new MutableLiveData<>(0);

    public PosAppViewModel(@NonNull Application application) {
        super(application);
        database = PosDatabase.getInstance(application.getApplicationContext());
        authRepo = new AuthRepository(database);
        inventoryRepo = new InventoryRepository(database);
        checkoutRepo = new CheckoutRepository(database);
        transactionRepo = new TransactionRepository(database);
        reportService = new ProfitLossReportService(database);
        backupService = new LocalBackupService(database);
        bootstrapRoute();
    }

    public void runIo(@NonNull Runnable task) {
        if (ioExecutor.isShutdown()) return;
        try {
            ioExecutor.execute(() -> {
                try {
                    task.run();
                } catch (Throwable t) {
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ASYNC,
                            "Error tak terduga pada background IO: " + t.getMessage(), true);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // ViewModel sudah cleared; abaikan tugas terlambat secara aman
        }
    }

    public boolean isSplashCompleted() {
        return splashCompleted.get();
    }

    public void markSplashCompleted() {
        splashCompleted.set(true);
    }

    public boolean tryBeginCheckout() {
        return checkoutInFlight.compareAndSet(false, true);
    }

    public void endCheckout() {
        checkoutInFlight.set(false);
    }

    public boolean isCheckoutInFlight() {
        return checkoutInFlight.get();
    }

    public void setPendingExportJson(@Nullable String json) {
        this.pendingExportJson = json;
    }

    @Nullable
    public String consumePendingExportJson() {
        String val = this.pendingExportJson;
        this.pendingExportJson = null;
        return val;
    }

    public void setPendingMediaTarget(@Nullable String target) {
        this.pendingMediaTarget = target;
    }

    @Nullable
    public String consumePendingMediaTarget() {
        String val = this.pendingMediaTarget;
        this.pendingMediaTarget = null;
        return val;
    }

    /** Membaca stream UTF-8 dengan batas maksimum byte agar berkas raksasa tidak memicu OOM. */
    @NonNull
    public static String readUtf8Bounded(@NonNull InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("Ukuran berkas melebihi batas aman (" + (maxBytes / (1024 * 1024)) + " MB).");
            }
            baos.write(buf, 0, n);
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    @NonNull public PosDatabase getDatabase() { return database; }
    @NonNull public AuthRepository getAuthRepo() { return authRepo; }
    @NonNull public InventoryRepository getInventoryRepo() { return inventoryRepo; }
    @NonNull public CheckoutRepository getCheckoutRepo() { return checkoutRepo; }
    @NonNull public TransactionRepository getTransactionRepo() { return transactionRepo; }
    @NonNull public ProfitLossReportService getReportService() { return reportService; }
    @NonNull public LocalBackupService getBackupService() { return backupService; }
    @NonNull public BarcodeDebouncer getBarcodeDebouncer() { return barcodeDebouncer; }

    @NonNull public LiveData<ScreenRoute> getScreenRoute() { return screenRoute; }
    @NonNull public LiveData<StoreEntity> getCurrentStore() { return currentStore; }
    @NonNull public LiveData<UserEntity> getCurrentUser() { return currentUser; }
    @NonNull public LiveData<Boolean> getAppLockEnabled() { return appLockEnabled; }
    @NonNull public LiveData<AppTab> getSelectedTab() { return selectedTab; }
    @NonNull public LiveData<CartState> getCartState() { return cartState; }
    @NonNull public LiveData<Integer> getDataVersion() { return dataVersion; }

    @Nullable
    public StoreEntity getStoreValue() {
        return currentStore.getValue();
    }

    @Nullable
    public UserEntity getUserValue() {
        return currentUser.getValue();
    }

    public boolean isAppLockEnabledValue() {
        Boolean value = appLockEnabled.getValue();
        return value == null || value;
    }

    public void setAppLockEnabledInMemory(boolean enabled) {
        updateLiveData(appLockEnabled, enabled);
    }

    @NonNull
    public CartState getCartValue() {
        return cartManager.getState();
    }

    private static <T> void updateLiveData(@NonNull MutableLiveData<T> target, @Nullable T value) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            target.setValue(value);
        } else {
            target.postValue(value);
        }
    }

    public void bootstrapRoute() {
        runIo(() -> {
            try {
                boolean lockEnabled = authRepo.isAppLockEnabled();
                appLockEnabled.postValue(lockEnabled);
                StoreEntity store = database.storeDao().getPrimaryStore();
                if (store == null) {
                    currentStore.postValue(null);
                    currentUser.postValue(null);
                    screenRoute.postValue(ScreenRoute.SETUP);
                } else {
                    currentStore.postValue(store);
                    if (currentUser.getValue() != null) {
                        screenRoute.postValue(ScreenRoute.MAIN);
                    } else if (!lockEnabled) {
                        UserEntity owner = authRepo.getSingleOwnerAccount(store.storeId);
                        if (owner != null) {
                            currentUser.postValue(owner);
                            selectedTab.postValue(AppTab.KASIR);
                            screenRoute.postValue(ScreenRoute.MAIN);
                        } else {
                            screenRoute.postValue(ScreenRoute.PIN_LOGIN);
                        }
                    } else {
                        screenRoute.postValue(ScreenRoute.PIN_LOGIN);
                    }
                }
            } catch (Exception e) {
                KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ASYNC,
                        "Gagal memuat rute awal DB: " + e.getMessage(), true);
                screenRoute.postValue(ScreenRoute.SETUP);
            }
        });
    }

    public void onStoreReadyForLogin(@NonNull StoreEntity store) {
        updateLiveData(currentStore, store);
        updateLiveData(currentUser, null);
        clearCart();
        updateLiveData(screenRoute, ScreenRoute.PIN_LOGIN);
    }

    public void onStoreReadyAfterSetup(
            @NonNull StoreEntity store,
            @Nullable UserEntity owner,
            boolean lockEnabled) {
        updateLiveData(appLockEnabled, lockEnabled);
        if (!lockEnabled && owner != null) {
            onLoginSuccess(owner, store);
        } else {
            onStoreReadyForLogin(store);
        }
    }

    public void onLoginSuccess(@NonNull UserEntity user, @NonNull StoreEntity store) {
        updateLiveData(currentStore, store);
        updateLiveData(currentUser, user);
        clearCart();
        updateLiveData(selectedTab, AppTab.KASIR);
        updateLiveData(screenRoute, ScreenRoute.MAIN);
        notifyDataChanged();
    }

    public void logoutToPinScreen() {
        clearCart();
        updateLiveData(screenRoute, ScreenRoute.PIN_LOGIN);
        updateLiveData(currentUser, null);
        updateLiveData(selectedTab, AppTab.KASIR);
    }

    public void onStoreResetCompleted() {
        clearCart();
        updateLiveData(appLockEnabled, true);
        updateLiveData(screenRoute, ScreenRoute.SETUP);
        updateLiveData(currentUser, null);
        updateLiveData(currentStore, null);
        updateLiveData(selectedTab, AppTab.KASIR);
    }

    public void updateStoreInMemory(@NonNull StoreEntity store) {
        updateLiveData(currentStore, store);
        notifyDataChanged();
    }

    public void updateUserInMemory(@NonNull UserEntity user) {
        updateLiveData(currentUser, user);
    }

    /** Menyelaraskan snapshot item keranjang terhadap katalog aktif terbaru dari DB. */
    public int reconcileCartWithCatalog(@NonNull List<ProductWithUnits> activeProducts) {
        if (cartManager.getState().isEmpty()) return 0;
        Map<String, ProductWithUnits> byId = new HashMap<>(activeProducts.size());
        for (ProductWithUnits pw : activeProducts) {
            byId.put(pw.product.productId, pw);
        }
        int changed = cartManager.reconcileWithCatalog(byId);
        if (changed > 0) {
            updateLiveData(cartState, cartManager.getState());
        }
        return changed;
    }

    public boolean selectTab(@NonNull AppTab tab) {
        if (currentUser.getValue() == null) {
            return false;
        }
        if (selectedTab.getValue() != tab) {
            updateLiveData(selectedTab, tab);
        }
        return true;
    }

    public void notifyDataChanged() {
        updateLiveData(dataVersion, dataVersionCounter.incrementAndGet());
    }

    @NonNull
    public CartMutationResult addToCart(@NonNull ProductEntity product, @NonNull ProductUnitEntity unit, int qty) {
        CartMutationResult res = cartManager.addItem(product, unit, qty);
        if (res.success) {
            updateLiveData(cartState, cartManager.getState());
        }
        return res;
    }

    @NonNull
    public CartMutationResult updateCartQty(@NonNull String key, int newQty) {
        CartMutationResult res = cartManager.updateItemQty(key, newQty);
        if (res.success) {
            updateLiveData(cartState, cartManager.getState());
        }
        return res;
    }

    @NonNull
    public CartMutationResult setCartItemDiscount(@NonNull String key, long discount) {
        CartMutationResult res = cartManager.setItemDiscount(key, discount);
        if (res.success) {
            updateLiveData(cartState, cartManager.getState());
        }
        return res;
    }

    @NonNull
    public CartMutationResult setCartOrderDiscount(long discount) {
        CartMutationResult res = cartManager.setOrderDiscount(discount);
        if (res.success) {
            updateLiveData(cartState, cartManager.getState());
        }
        return res;
    }

    public void removeCartItem(@NonNull String key) {
        cartManager.removeItem(key);
        updateLiveData(cartState, cartManager.getState());
    }

    public void clearCart() {
        cartManager.clearCart();
        updateLiveData(cartState, cartManager.getState());
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        pendingExportJson = null;
        pendingMediaTarget = null;
        ioExecutor.shutdown();
    }
}
