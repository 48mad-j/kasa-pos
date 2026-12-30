package com.nata.pos.demo.ui.common;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.data.repository.InventoryRepository;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.PosAppViewModel;
import com.nata.pos.demo.R;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Form Tambah / Edit Barang bersama untuk tab Barang dan Tambah Cepat dari scan barcode Kasir.
 * Dilengkapi pemilih foto opsional, kalender DatePicker kedaluwarsa, dan validasi stok/harga aman.
 */
public final class ProductFormDialogHelper {
    private static final String[] BULAN_ID = {
        "Jan", "Feb", "Mar", "Apr", "Mei", "Jun",
        "Jul", "Agu", "Sep", "Okt", "Nov", "Des"
    };

    public interface PhotoPickerBridge {
        void requestPickPhoto(@NonNull PhotoPickCallback callback);
        void clearPendingPhotoCallback();
    }

    public interface PhotoPickCallback {
        void onPhotoPicked(@NonNull Uri uri);
    }

    public interface OnSavedListener {
        void onSaved(@NonNull ProductWithUnits saved, boolean addMore);
    }

    /** Hasil perhitungan otomatis satuan barang curah (satuan dasar 1/4 kg, tambahan 1/2 kg dan Kg). */
    public static final class BulkQuarterSpec {
        public final long costPerQuarter;
        public final long sellPerQuarter;
        public final long sellPerHalf;
        public final long sellPerKg;
        public final int stockQuarters;
        public final int minStockQuarters;

        public BulkQuarterSpec(
                long costPerQuarter,
                long sellPerQuarter,
                long sellPerHalf,
                long sellPerKg,
                int stockQuarters,
                int minStockQuarters) {
            this.costPerQuarter = costPerQuarter;
            this.sellPerQuarter = sellPerQuarter;
            this.sellPerHalf = sellPerHalf;
            this.sellPerKg = sellPerKg;
            this.stockQuarters = stockQuarters;
            this.minStockQuarters = minStockQuarters;
        }
    }

    private ProductFormDialogHelper() {}

    /**
     * Menghitung pecahan satuan curah berbasis bilangan bulat (tanpa galat desimal):
     * satuan dasar = 1/4 kg, satuan 1/2 kg = isi 2, satuan Kg = isi 4.
     * Harga eceran 1/4 kg dan 1/2 kg dibulatkan ke atas kelipatan Rp500 agar praktis untuk warung.
     */
    @NonNull
    public static BulkQuarterSpec calculateBulkQuarterSpec(long costPerKg, long sellPerKg, int stockKg) {
        long safeCost = Math.max(0L, costPerKg);
        long safeSell = Math.max(0L, sellPerKg);
        int safeStockKg = Math.max(0, stockKg);

        long costPerQuarter = Math.round(safeCost / 4.0);
        long rawQuarterSell = safeSell == 0L ? 0L : ((safeSell + 3L) / 4L);
        long rawHalfSell = safeSell == 0L ? 0L : ((safeSell + 1L) / 2L);
        long sellPerQuarter = roundUpToStep(rawQuarterSell, 500L);
        long sellPerHalf = roundUpToStep(rawHalfSell, 500L);

        int stockQuarters;
        try {
            stockQuarters = Math.multiplyExact(safeStockKg, 4);
        } catch (ArithmeticException e) {
            stockQuarters = Integer.MAX_VALUE;
        }
        return new BulkQuarterSpec(costPerQuarter, sellPerQuarter, sellPerHalf, safeSell, stockQuarters, 8);
    }

    /** Memvalidasi input angka non-negatif agar tidak overflow saat dikonversi ke {@code int}. */
    public static int parseBoundedNonNegativeInt(@NonNull String raw, @NonNull String fieldLabel) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return 0;
        Long val = CurrencyFormatter.parseRupiah(trimmed);
        if (val == null || val < 0L || val > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    fieldLabel + " harus berupa bilangan bulat antara 0 sampai " + Integer.MAX_VALUE + ".");
        }
        return val.intValue();
    }

    private static long roundUpToStep(long value, long step) {
        if (value <= 0L || step <= 1L) return Math.max(0L, value);
        long rem = value % step;
        return rem == 0L ? value : (value + (step - rem));
    }

    /** Memformat tanggal ISO {@code YYYY-MM-DD} ke format ramah pengguna Indonesia (mis. {@code 30 Des 2026}). */
    @NonNull
    public static String formatExpiryDisplay(@Nullable String isoDate) {
        if (isoDate == null || isoDate.trim().isEmpty()) return "";
        try {
            LocalDate d = LocalDate.parse(isoDate.trim());
            return d.getDayOfMonth() + " " + BULAN_ID[d.getMonthValue() - 1] + " " + d.getYear();
        } catch (Exception e) {
            return isoDate.trim();
        }
    }

    /** Memformat tanggal pilihan DatePicker ke ISO {@code YYYY-MM-DD} untuk disimpan di database. */
    @NonNull
    public static String toIsoDate(int year, int monthZeroBased, int dayOfMonth) {
        return LocalDate.of(year, monthZeroBased + 1, dayOfMonth)
                .format(DateTimeFormatter.ISO_LOCAL_DATE);
    }

    /** Membuka form Tambah / Edit barang untuk manajemen katalog (tab Barang). */
    @NonNull
    public static Dialog showInventoryForm(
            @NonNull Fragment host,
            @NonNull PosAppViewModel viewModel,
            @NonNull BarcodeSheet scanner,
            @NonNull PhotoPickerBridge photoBridge,
            @Nullable ProductWithUnits existing,
            @Nullable OnSavedListener onSaved,
            @Nullable Runnable onDismiss) {
        return showInternal(host, viewModel, scanner, photoBridge, existing, null, false, onSaved, onDismiss);
    }

    /**
     * Membuka form Tambah Barang Cepat saat kasir memindai barcode yang belum terdaftar:
     * barcode otomatis terisi, stok awal default 1, dan setelah disimpan langsung masuk keranjang.
     */
    @NonNull
    public static Dialog showQuickAddForScannedBarcode(
            @NonNull Fragment host,
            @NonNull PosAppViewModel viewModel,
            @NonNull BarcodeSheet scanner,
            @NonNull PhotoPickerBridge photoBridge,
            @NonNull String scannedBarcode,
            @NonNull OnSavedListener onSaved,
            @Nullable Runnable onDismiss) {
        return showInternal(host, viewModel, scanner, photoBridge, null, scannedBarcode, true, onSaved, onDismiss);
    }

    @NonNull
    private static Dialog showInternal(
            @NonNull Fragment host,
            @NonNull PosAppViewModel viewModel,
            @NonNull BarcodeSheet scanner,
            @NonNull PhotoPickerBridge photoBridge,
            @Nullable ProductWithUnits existing,
            @Nullable String prefillBarcode,
            boolean quickAddFromKasir,
            @Nullable OnSavedListener onSaved,
            @Nullable Runnable onDismiss) {
        Context ctx = host.requireContext();
        Handler mainHandler = new Handler(Looper.getMainLooper());
        View form = LayoutInflater.from(ctx).inflate(R.layout.dialog_product_form, null, false);

        TextView tvQuickBanner = form.findViewById(R.id.tvFormQuickAddBanner);
        View panelPhotoBox = form.findViewById(R.id.panelFormPhotoBox);
        ImageView ivPhotoPreview = form.findViewById(R.id.ivFormPhotoPreview);
        View ivPhotoPlaceholderIcon = form.findViewById(R.id.ivFormPhotoPlaceholderIcon);
        TextView tvPhotoTitle = form.findViewById(R.id.tvFormPhotoTitle);
        TextView tvPhotoSub = form.findViewById(R.id.tvFormPhotoSub);
        MaterialButton btnPickPhoto = form.findViewById(R.id.btnFormPickPhoto);
        MaterialButton btnRemovePhoto = form.findViewById(R.id.btnFormRemovePhoto);
        TextInputEditText etName = form.findViewById(R.id.etFormProdName);
        TextInputLayout tilBarcode = form.findViewById(R.id.tilFormProdBarcode);
        TextInputEditText etBarcode = form.findViewById(R.id.etFormProdBarcode);
        TextInputEditText etCategory = form.findViewById(R.id.etFormProdCategory);
        TextInputEditText etCost = form.findViewById(R.id.etFormProdCost);
        TextInputEditText etSell = form.findViewById(R.id.etFormProdSell);
        TextInputEditText etBaseUnit = form.findViewById(R.id.etFormProdBaseUnit);
        TextInputEditText etStock = form.findViewById(R.id.etFormProdStock);
        TextInputEditText etMinStock = form.findViewById(R.id.etFormProdMinStock);
        TextInputLayout tilExpiry = form.findViewById(R.id.tilFormProdExpiry);
        TextInputEditText etExpiry = form.findViewById(R.id.etFormProdExpiry);
        MaterialButton btnClearExpiry = form.findViewById(R.id.btnFormClearExpiry);
        LinearLayout containerExtra = form.findViewById(R.id.containerExtraUnits);
        MaterialButton btnBulkPreset = form.findViewById(R.id.btnFormBulkQuarterPreset);
        MaterialButton btnSaveAddMore = form.findViewById(R.id.btnFormSaveAndAddMore);
        MaterialButton btnSaveFinish = form.findViewById(R.id.btnFormSaveAndFinish);

        final String[] selectedExpiryIso = {existing != null ? existing.product.expiredDate : null};
        final String[] existingPhotoPath = {existing != null ? existing.product.photoPath : null};
        final Uri[] pendingPickedPhotoUri = {null};
        final boolean[] photoRemoved = {false};
        final Dialog[] activeChildDialog = {null};
        final AtomicLong photoPreviewSeq = new AtomicLong(0L);
        final int previewPx = Math.max(152, Math.round(76f * ctx.getResources().getDisplayMetrics().density * 2f));

        Runnable syncExpiryField = () -> {
            String iso = selectedExpiryIso[0];
            if (iso == null || iso.trim().isEmpty()) {
                etExpiry.setText("");
                btnClearExpiry.setVisibility(View.GONE);
            } else {
                etExpiry.setText(formatExpiryDisplay(iso));
                btnClearExpiry.setVisibility(View.VISIBLE);
            }
        };

        View.OnClickListener openDatePicker = v -> {
            if (activeChildDialog[0] != null && activeChildDialog[0].isShowing()) {
                activeChildDialog[0].dismiss();
            }
            LocalDate initial = LocalDate.now();
            if (selectedExpiryIso[0] != null && !selectedExpiryIso[0].trim().isEmpty()) {
                try {
                    initial = LocalDate.parse(selectedExpiryIso[0].trim());
                } catch (Exception ignored) {
                    initial = LocalDate.now();
                }
            }
            DatePickerDialog picker = new DatePickerDialog(
                    ctx,
                    (dp, year, month, dayOfMonth) -> {
                        selectedExpiryIso[0] = toIsoDate(year, month, dayOfMonth);
                        syncExpiryField.run();
                    },
                    initial.getYear(),
                    initial.getMonthValue() - 1,
                    initial.getDayOfMonth());
            picker.setOnDismissListener(d -> {
                if (activeChildDialog[0] == picker) activeChildDialog[0] = null;
            });
            activeChildDialog[0] = picker;
            picker.show();
        };
        etExpiry.setOnClickListener(openDatePicker);
        if (tilExpiry != null) {
            tilExpiry.setEndIconOnClickListener(openDatePicker);
        }
        btnClearExpiry.setOnClickListener(v -> {
            selectedExpiryIso[0] = null;
            syncExpiryField.run();
        });

        Runnable showEmptyPhotoState = () -> {
            ivPhotoPreview.setImageDrawable(null);
            ivPhotoPreview.setVisibility(View.GONE);
            ivPhotoPlaceholderIcon.setVisibility(View.VISIBLE);
            tvPhotoTitle.setText("Tambah foto");
            tvPhotoSub.setText("Opsional. Tampil di mode Grid Kasir.");
            btnPickPhoto.setText("Pilih foto");
            btnRemovePhoto.setVisibility(View.GONE);
        };

        Runnable syncPhotoPreview = () -> {
            final long seq = photoPreviewSeq.incrementAndGet();
            if (pendingPickedPhotoUri[0] != null) {
                final Uri uri = pendingPickedPhotoUri[0];
                final Context appCtx = ctx.getApplicationContext();
                viewModel.runIo(() -> {
                    Bitmap bmp = null;
                    try {
                        bmp = StoreMediaHelper.decodeSampledFromUri(appCtx, uri, previewPx);
                    } catch (Exception ignored) {
                        bmp = null;
                    }
                    final Bitmap resultBmp = bmp;
                    mainHandler.post(() -> {
                        if (!host.isAdded() || seq != photoPreviewSeq.get()) return;
                        if (resultBmp != null) {
                            ivPhotoPreview.setImageBitmap(resultBmp);
                            ivPhotoPreview.setVisibility(View.VISIBLE);
                            ivPhotoPlaceholderIcon.setVisibility(View.GONE);
                            tvPhotoTitle.setText("Foto baru dipilih");
                            tvPhotoSub.setText("Foto akan disimpan saat menekan Simpan.");
                            btnPickPhoto.setText("Ganti foto");
                            btnRemovePhoto.setVisibility(View.VISIBLE);
                        } else {
                            pendingPickedPhotoUri[0] = null;
                            showEmptyPhotoState.run();
                            Toast.makeText(ctx, "File foto tidak dapat dibaca.", Toast.LENGTH_SHORT).show();
                        }
                    });
                });
            } else if (!photoRemoved[0]
                    && existingPhotoPath[0] != null
                    && !existingPhotoPath[0].trim().isEmpty()) {
                StoreMediaHelper.bindProductPhotoAsync(ivPhotoPreview, existingPhotoPath[0], previewPx, loaded -> {
                    if (!host.isAdded() || seq != photoPreviewSeq.get()) return;
                    if (loaded) {
                        ivPhotoPreview.setVisibility(View.VISIBLE);
                        ivPhotoPlaceholderIcon.setVisibility(View.GONE);
                        tvPhotoTitle.setText("Foto produk terpasang");
                        tvPhotoSub.setText("Opsional. Ganti atau hapus kapan saja.");
                        btnPickPhoto.setText("Ganti foto");
                        btnRemovePhoto.setVisibility(View.VISIBLE);
                    } else {
                        showEmptyPhotoState.run();
                    }
                });
            } else {
                showEmptyPhotoState.run();
            }
        };

        View.OnClickListener openPhotoPicker = v -> photoBridge.requestPickPhoto(uri -> {
            pendingPickedPhotoUri[0] = uri;
            photoRemoved[0] = false;
            syncPhotoPreview.run();
        });
        panelPhotoBox.setOnClickListener(openPhotoPicker);
        btnPickPhoto.setOnClickListener(openPhotoPicker);
        btnRemovePhoto.setOnClickListener(v -> {
            pendingPickedPhotoUri[0] = null;
            photoRemoved[0] = true;
            syncPhotoPreview.run();
        });

        if (tilBarcode != null) {
            tilBarcode.setEndIconOnClickListener(v -> scanner.show(false, (view, code) -> {
                etBarcode.setText(code);
                scanner.dismiss();
            }, view -> ((TextView) view.findViewById(R.id.btnScannerSubmit)).setText("Gunakan")));
        }

        List<ExtraUnitRow> extraRows = new ArrayList<>();
        form.findViewById(R.id.btnFormAddExtraUnit)
                .setOnClickListener(v -> addExtraUnitRow(ctx, containerExtra, extraRows, null, "", "", ""));

        if (btnBulkPreset != null) {
            if (existing != null) {
                btnBulkPreset.setVisibility(View.GONE);
            } else {
                btnBulkPreset.setVisibility(View.VISIBLE);
                btnBulkPreset.setOnClickListener(v -> {
                    if (activeChildDialog[0] != null && activeChildDialog[0].isShowing()) {
                        activeChildDialog[0].dismiss();
                    }
                    Dialog child = showBulkQuarterPresetDialog(
                            ctx,
                            quickAddFromKasir ? 1 : 10,
                            spec -> {
                                etBaseUnit.setText("1/4 kg");
                                etCost.setText(String.valueOf(spec.costPerQuarter));
                                etSell.setText(String.valueOf(spec.sellPerQuarter));
                                containerExtra.removeAllViews();
                                extraRows.clear();
                                addExtraUnitRow(ctx, containerExtra, extraRows, null,
                                        "1/2 kg", "2", String.valueOf(spec.sellPerHalf));
                                addExtraUnitRow(ctx, containerExtra, extraRows, null,
                                        "Kg", "4", String.valueOf(spec.sellPerKg));
                                int appliedStock = quickAddFromKasir
                                        ? Math.max(1, spec.stockQuarters)
                                        : spec.stockQuarters;
                                etStock.setText(String.valueOf(appliedStock));
                                etMinStock.setText(String.valueOf(spec.minStockQuarters));
                                Toast.makeText(ctx,
                                        "Satuan curah 1/4 kg, 1/2 kg, dan Kg diterapkan. Cek harga lalu simpan.",
                                        Toast.LENGTH_LONG).show();
                            });
                    child.setOnDismissListener(d -> {
                        if (activeChildDialog[0] == child) activeChildDialog[0] = null;
                    });
                    activeChildDialog[0] = child;
                });
            }
        }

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
            for (ProductUnitEntity u : existing.units) {
                if (!u.isBase) {
                    addExtraUnitRow(ctx, containerExtra, extraRows, u.unitId,
                            u.unitName, String.valueOf(u.conversionQty), String.valueOf(u.unitPrice));
                }
            }
            btnSaveAddMore.setVisibility(View.GONE);
            btnSaveFinish.setText("Simpan Perubahan");
        } else if (quickAddFromKasir) {
            if (prefillBarcode != null && !prefillBarcode.trim().isEmpty()) {
                etBarcode.setText(prefillBarcode.trim());
                tvQuickBanner.setText("Barcode " + prefillBarcode.trim()
                        + " belum terdaftar. Lengkapi nama dan harga untuk langsung masuk ke keranjang.");
            } else {
                tvQuickBanner.setText("Produk belum terdaftar. Lengkapi data untuk langsung masuk ke keranjang.");
            }
            tvQuickBanner.setVisibility(View.VISIBLE);
            etStock.setText("1");
            btnSaveAddMore.setVisibility(View.GONE);
            btnSaveFinish.setText("Simpan & Masuk Keranjang");
            btnSaveFinish.setBackgroundTintList(ColorStateList.valueOf(ctx.getColor(R.color.dokan_primary)));
            btnSaveFinish.setTextColor(ctx.getColor(R.color.dokan_on_primary));
            btnSaveFinish.setStrokeWidth(0);
        }

        syncExpiryField.run();
        syncPhotoPreview.run();

        String dialogTitle = existing != null
                ? "Ubah Barang"
                : (quickAddFromKasir ? "Produk Belum Terdaftar" : "Tambah Barang Baru");

        Dialog dialog = new MaterialAlertDialogBuilder(ctx)
                .setTitle(dialogTitle)
                .setView(form)
                .setNegativeButton(R.string.action_cancel, null)
                .create();
        dialog.setOnDismissListener(d -> {
            if (activeChildDialog[0] != null && activeChildDialog[0].isShowing()) {
                activeChildDialog[0].dismiss();
            }
            activeChildDialog[0] = null;
            photoBridge.clearPendingPhotoCallback();
            if (onDismiss != null) onDismiss.run();
        });

        final boolean[] savingProduct = {false};
        View.OnClickListener handleSave = v -> {
            if (savingProduct[0]) return;
            boolean addMore = !quickAddFromKasir && (v.getId() == R.id.btnFormSaveAndAddMore);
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
                    int convQty = parseBoundedNonNegativeInt(convStr, "Isi satuan " + (uName.isEmpty() ? "tambahan" : uName));
                    drafts.add(new InventoryRepository.ProductUnitDraft(
                            row.unitId, uName, convQty, parseRawLong(priceStr)));
                }

                final String prodName = readText(etName);
                final String prodBarcode = readText(etBarcode);
                final String prodCategory = readText(etCategory);
                final String prodBaseUnit = readText(etBaseUnit);
                final long prodCost = parseLongOrZero(etCost);
                final long prodSell = parseLongOrZero(etSell);
                final int prodStock = parseBoundedNonNegativeInt(readText(etStock), "Jumlah stok");
                final int prodMinStock = parseBoundedNonNegativeInt(readText(etMinStock), "Pengingat stok tipis");
                final String prodExpiry = selectedExpiryIso[0];
                final Uri pickedUriSnapshot = pendingPickedPhotoUri[0];
                final String existingPathSnapshot = existingPhotoPath[0];
                final boolean removedSnapshot = photoRemoved[0];
                final Context appContext = ctx.getApplicationContext();

                if (quickAddFromKasir && prodStock < 1) {
                    Toast.makeText(ctx, "Jumlah stok minimal 1 agar langsung masuk ke keranjang.", Toast.LENGTH_LONG).show();
                    etStock.requestFocus();
                    return;
                }

                savingProduct[0] = true;
                btnSaveAddMore.setEnabled(false);
                btnSaveFinish.setEnabled(false);

                viewModel.runIo(() -> {
                    String newlyPersistedPath = null;
                    String oldPathToDeleteAfterSave = null;
                    try {
                        String finalPhotoPath = existingPathSnapshot;
                        if (pickedUriSnapshot != null) {
                            newlyPersistedPath = StoreMediaHelper.persistProductPhotoFromUri(
                                    appContext,
                                    pickedUriSnapshot,
                                    existing != null ? existing.product.productId : "prod");
                            finalPhotoPath = newlyPersistedPath;
                            if (existingPathSnapshot != null && !existingPathSnapshot.equals(newlyPersistedPath)) {
                                oldPathToDeleteAfterSave = existingPathSnapshot;
                            }
                        } else if (removedSnapshot) {
                            finalPhotoPath = null;
                            oldPathToDeleteAfterSave = existingPathSnapshot;
                        }

                        InventoryRepository.SaveProductInput input = new InventoryRepository.SaveProductInput(
                                store.storeId, user.userId, user.role,
                                existing != null ? existing.product.productId : null,
                                prodName, prodBarcode, prodCategory, prodBaseUnit,
                                prodCost, prodSell, prodStock, prodMinStock,
                                prodExpiry, drafts, finalPhotoPath);
                        ProductWithUnits saved = viewModel.getInventoryRepo().saveProduct(input);
                        if (oldPathToDeleteAfterSave != null) {
                            StoreMediaHelper.deleteProductPhotoQuietly(appContext, oldPathToDeleteAfterSave);
                        }
                        viewModel.notifyDataChanged();
                        mainHandler.post(() -> {
                            savingProduct[0] = false;
                            if (!host.isAdded() || host.getView() == null) return;
                            btnSaveAddMore.setEnabled(true);
                            btnSaveFinish.setEnabled(true);
                            if (onSaved != null) {
                                onSaved.onSaved(saved, addMore);
                            }
                            if (addMore) {
                                existingPhotoPath[0] = null;
                                pendingPickedPhotoUri[0] = null;
                                photoRemoved[0] = false;
                                selectedExpiryIso[0] = null;
                                syncPhotoPreview.run();
                                syncExpiryField.run();
                                etName.setText("");
                                etBarcode.setText("");
                                etCost.setText("");
                                etSell.setText("");
                                etStock.setText("1");
                                containerExtra.removeAllViews();
                                extraRows.clear();
                                etName.requestFocus();
                            } else {
                                dialog.dismiss();
                            }
                        });
                    } catch (Exception e) {
                        if (newlyPersistedPath != null) {
                            StoreMediaHelper.deleteProductPhotoQuietly(appContext, newlyPersistedPath);
                        }
                        mainHandler.post(() -> {
                            savingProduct[0] = false;
                            if (!host.isAdded() || host.getView() == null) return;
                            btnSaveAddMore.setEnabled(true);
                            btnSaveFinish.setEnabled(true);
                            Toast.makeText(ctx, e.getMessage(), Toast.LENGTH_LONG).show();
                        });
                    }
                });
            } catch (Exception e) {
                Toast.makeText(ctx, "Input tidak valid: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        };

        btnSaveAddMore.setOnClickListener(handleSave);
        btnSaveFinish.setOnClickListener(handleSave);
        dialog.show();
        if (quickAddFromKasir) {
            etName.requestFocus();
        }
        return dialog;
    }

    private static void addExtraUnitRow(
            @NonNull Context ctx,
            @NonNull LinearLayout container,
            @NonNull List<ExtraUnitRow> rows,
            @Nullable String unitId,
            @NonNull String name,
            @NonNull String conv,
            @NonNull String price) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout rowLayout = new LinearLayout(ctx);
        rowLayout.setOrientation(LinearLayout.HORIZONTAL);
        rowLayout.setPadding(0, (int) (6 * d), 0, (int) (6 * d));

        int hPad = (int) (10 * d);
        int minH = (int) (48 * d);
        int gap = (int) (6 * d);
        int textColor = ctx.getColor(R.color.dokan_text);
        int hintColor = ctx.getColor(R.color.dokan_muted);

        EditText etName = new EditText(ctx);
        etName.setHint("Satuan (Dus)");
        etName.setText(name);
        etName.setMinHeight(minH);
        etName.setBackgroundResource(R.drawable.bg_dokan_input);
        etName.setPadding(hPad, 0, hPad, 0);
        etName.setTextSize(13f);
        etName.setTextColor(textColor);
        etName.setHintTextColor(hintColor);
        LinearLayout.LayoutParams lpName = new LinearLayout.LayoutParams(0, minH, 1.2f);
        lpName.setMarginEnd(gap);
        etName.setLayoutParams(lpName);

        EditText etConv = new EditText(ctx);
        etConv.setHint("Isi");
        etConv.setInputType(InputType.TYPE_CLASS_NUMBER);
        etConv.setText(conv);
        etConv.setMinHeight(minH);
        etConv.setBackgroundResource(R.drawable.bg_dokan_input);
        etConv.setPadding(hPad, 0, hPad, 0);
        etConv.setTextSize(13f);
        etConv.setTextColor(textColor);
        etConv.setHintTextColor(hintColor);
        etConv.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams lpConv = new LinearLayout.LayoutParams(0, minH, 0.8f);
        lpConv.setMarginEnd(gap);
        etConv.setLayoutParams(lpConv);

        EditText etPrice = new EditText(ctx);
        etPrice.setHint("Harga Rp");
        etPrice.setInputType(InputType.TYPE_CLASS_NUMBER);
        etPrice.setText(price);
        etPrice.setMinHeight(minH);
        etPrice.setBackgroundResource(R.drawable.bg_dokan_input);
        etPrice.setPadding(hPad, 0, hPad, 0);
        etPrice.setTextSize(13f);
        etPrice.setTextColor(textColor);
        etPrice.setHintTextColor(hintColor);
        etPrice.setFontFeatureSettings("tnum");
        etPrice.setLayoutParams(new LinearLayout.LayoutParams(0, minH, 1.2f));

        rowLayout.addView(etName);
        rowLayout.addView(etConv);
        rowLayout.addView(etPrice);
        container.addView(rowLayout);
        rows.add(new ExtraUnitRow(unitId, etName, etConv, etPrice));
    }

    private interface BulkQuarterApplyCallback {
        void onApply(@NonNull BulkQuarterSpec spec);
    }

    @NonNull
    private static Dialog showBulkQuarterPresetDialog(
            @NonNull Context ctx,
            int defaultStockKg,
            @NonNull BulkQuarterApplyCallback callback) {
        View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_bulk_quarter_preset, null, false);
        TextInputEditText etCostKg = view.findViewById(R.id.etBulkCostPerKg);
        TextInputEditText etSellKg = view.findViewById(R.id.etBulkSellPerKg);
        TextInputEditText etStockKg = view.findViewById(R.id.etBulkStockKg);
        TextView tvPreview = view.findViewById(R.id.tvBulkPresetPreview);

        etStockKg.setText(String.valueOf(Math.max(1, defaultStockKg)));

        Runnable updatePreview = () -> {
            long costKg = parseLongOrZero(etCostKg);
            long sellKg = parseLongOrZero(etSellKg);
            int stockKg = (int) Math.min(Integer.MAX_VALUE / 4, Math.max(0L, parseLongOrZero(etStockKg)));
            BulkQuarterSpec spec = calculateBulkQuarterSpec(costKg, sellKg, stockKg);
            tvPreview.setText("Otomatis diisi ke form:\n"
                    + "• Satuan dasar 1/4 kg: modal " + CurrencyFormatter.formatRupiah(spec.costPerQuarter)
                    + " · jual " + CurrencyFormatter.formatRupiah(spec.sellPerQuarter) + "\n"
                    + "• Satuan 1/2 kg (isi 2): " + CurrencyFormatter.formatRupiah(spec.sellPerHalf) + "\n"
                    + "• Satuan Kg (isi 4): " + CurrencyFormatter.formatRupiah(spec.sellPerKg) + "\n"
                    + "• Stok: " + spec.stockQuarters + " x 1/4 kg (" + stockKg + " Kg)\n\n"
                    + "Harga eceran tetap bisa diubah manual setelah diterapkan.");
        };

        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updatePreview.run(); }
        };
        etCostKg.addTextChangedListener(watcher);
        etSellKg.addTextChangedListener(watcher);
        etStockKg.addTextChangedListener(watcher);
        updatePreview.run();

        androidx.appcompat.app.AlertDialog presetDialog = new MaterialAlertDialogBuilder(ctx)
                .setTitle("Atur Cepat Barang Curah")
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Terapkan", null)
                .create();
        presetDialog.setOnShowListener(d -> presetDialog
                .getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(btn -> {
                    long costKg = parseLongOrZero(etCostKg);
                    long sellKg = parseLongOrZero(etSellKg);
                    int stockKg = (int) Math.min(Integer.MAX_VALUE / 4, Math.max(0L, parseLongOrZero(etStockKg)));
                    if (sellKg <= 0L) {
                        etSellKg.setError("Isi harga jual per 1 Kg");
                        etSellKg.requestFocus();
                        return;
                    }
                    etSellKg.setError(null);
                    callback.onApply(calculateBulkQuarterSpec(costKg, sellKg, stockKg));
                    presetDialog.dismiss();
                }));
        presetDialog.show();
        return presetDialog;
    }

    @NonNull
    private static String readText(@Nullable TextInputEditText et) {
        return et != null && et.getText() != null ? et.getText().toString().trim() : "";
    }

    private static long parseLongOrZero(@Nullable TextInputEditText et) {
        return parseRawLong(readText(et));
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
