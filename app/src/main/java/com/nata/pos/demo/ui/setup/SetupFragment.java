package com.nata.pos.demo.ui.setup;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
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
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.repository.PosValidationException;
import com.nata.pos.core.service.LocalBackupService;
import com.nata.pos.demo.MainActivity;
import com.nata.pos.demo.PosAppViewModel;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.auth.BiometricAuthHelper;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;

import java.io.InputStream;

/**
 * Layar First-Time Setup Wizard 2 Langkah untuk mode 1 user:
 * Langkah 1: Identitas toko, PIN keamanan 4 digit, opsi kunci layar & sidik jari, paket.
 * Langkah 2: Pertanyaan pemulihan offline.
 */
public class SetupFragment extends Fragment {
    private PosAppViewModel viewModel;

    private View stepPane1;
    private View stepPane2;
    private TextView tvStepInd1;
    private TextView tvStepInd2;

    private TextView tvPrevMono;
    private TextView tvPrevStore;
    private TextView tvPrevMeta;

    private TextInputEditText etStoreName;
    private TextInputEditText etOwnerName;
    private TextInputEditText etSecurityPin;
    private SwitchMaterial switchAppLock;
    private SwitchMaterial switchBiometric;
    private TextView tvBiometricHint;
    private TextInputEditText etRecoveryQuestion;
    private TextInputEditText etRecoveryAnswer;
    private ChipGroup chipGroupPlan;
    private TextView tvSetupError;
    private MaterialButton btnPrev;
    private MaterialButton btnNext;
    private MaterialButton btnSubmit;
    private MaterialButton btnRestore;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable private Dialog activeDialog;
    private BiometricAuthHelper.Availability biometricAvailability = BiometricAuthHelper.Availability.UNAVAILABLE;
    private int currentStep = 1;
    private boolean isBusy = false;

    private final ActivityResultLauncher<String[]> openBackupLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onBackupFilePicked);

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_setup, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(PosAppViewModel.class);

        View header = view.findViewById(R.id.setupHeader);
        int baseTop = header.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(header, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), baseTop + sys.top, v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });

        stepPane1 = view.findViewById(R.id.setupStep1);
        stepPane2 = view.findViewById(R.id.setupStep2);
        tvStepInd1 = view.findViewById(R.id.tvSetupStepInd1);
        tvStepInd2 = view.findViewById(R.id.tvSetupStepInd2);

        tvPrevMono = view.findViewById(R.id.tvSetupPrevMono);
        tvPrevStore = view.findViewById(R.id.tvSetupPrevStore);
        tvPrevMeta = view.findViewById(R.id.tvSetupPrevMeta);

        etStoreName = view.findViewById(R.id.etSetupStoreName);
        etOwnerName = view.findViewById(R.id.etSetupOwnerName);
        etSecurityPin = view.findViewById(R.id.etSetupMasterPin);
        switchAppLock = view.findViewById(R.id.switchSetupAppLock);
        switchBiometric = view.findViewById(R.id.switchSetupBiometric);
        tvBiometricHint = view.findViewById(R.id.tvSetupBiometricHint);
        etRecoveryQuestion = view.findViewById(R.id.etSetupRecoveryQuestion);
        etRecoveryAnswer = view.findViewById(R.id.etSetupRecoveryAnswer);
        chipGroupPlan = view.findViewById(R.id.chipGroupPlan);
        tvSetupError = view.findViewById(R.id.tvSetupError);
        btnPrev = view.findViewById(R.id.btnSetupPrev);
        btnNext = view.findViewById(R.id.btnSetupNext);
        btnSubmit = view.findViewById(R.id.btnSetupSubmit);
        btnRestore = view.findViewById(R.id.btnSetupRestoreBackup);

        configureBiometricControl();

        TextWatcher previewWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateLivePreview(); }
        };
        etStoreName.addTextChangedListener(previewWatcher);
        etOwnerName.addTextChangedListener(previewWatcher);
        chipGroupPlan.setOnCheckedStateChangeListener((g, ids) -> updateLivePreview());
        switchAppLock.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!isChecked) {
                switchBiometric.setChecked(false);
            }
            updateBiometricSwitchEnabledState();
            updateLivePreview();
        });
        switchBiometric.setOnCheckedChangeListener((buttonView, isChecked) -> updateLivePreview());

        btnPrev.setOnClickListener(v -> {
            if (currentStep > 1) {
                currentStep--;
                renderWizardStep();
            }
        });
        btnNext.setOnClickListener(v -> {
            if (validateStep(1)) {
                currentStep = 2;
                renderWizardStep();
            }
        });
        btnSubmit.setOnClickListener(v -> {
            if (validateStep(2)) {
                submitSetup();
            }
        });
        btnRestore.setOnClickListener(v -> {
            if (isBusy) return;
            try {
                openBackupLauncher.launch(new String[]{"application/json", "text/plain", "*/*"});
            } catch (ActivityNotFoundException e) {
                showError("Perangkat tidak memiliki aplikasi pemilih berkas.");
            }
        });

        renderWizardStep();
        updateLivePreview();
    }

    private void configureBiometricControl() {
        biometricAvailability = BiometricAuthHelper.checkAvailability(requireContext());
        tvBiometricHint.setText(BiometricAuthHelper.describeAvailability(biometricAvailability));
        boolean ready = biometricAvailability == BiometricAuthHelper.Availability.READY;
        switchBiometric.setChecked(ready && switchAppLock.isChecked());
        updateBiometricSwitchEnabledState();
    }

    private void updateBiometricSwitchEnabledState() {
        boolean ready = biometricAvailability == BiometricAuthHelper.Availability.READY;
        switchBiometric.setEnabled(ready && switchAppLock.isChecked());
    }

    private void updateLivePreview() {
        String store = readText(etStoreName);
        String owner = readText(etOwnerName);
        boolean isPro = chipGroupPlan.getCheckedChipId() == R.id.chipPlanPro;
        boolean lockOn = switchAppLock.isChecked();
        boolean bioOn = lockOn && switchBiometric.isChecked();

        String storeDisplay = store.isEmpty() ? "Nama Toko Anda" : store;
        String ownerDisplay = owner.isEmpty() ? "Pemilik" : owner;
        String planDisplay = isPro ? "Plan Pro" : "Plan Free";
        String lockDisplay = !lockOn ? "Tanpa kunci" : (bioOn ? "PIN + Sidik jari" : "Kunci PIN");

        tvPrevMono.setText(MainActivity.extractInitials(storeDisplay));
        tvPrevStore.setText(storeDisplay);
        tvPrevMeta.setText(ownerDisplay + " · " + planDisplay + " · " + lockDisplay);
    }

    private void renderWizardStep() {
        stepPane1.setVisibility(currentStep == 1 ? View.VISIBLE : View.GONE);
        stepPane2.setVisibility(currentStep == 2 ? View.VISIBLE : View.GONE);

        btnPrev.setVisibility(currentStep > 1 ? View.VISIBLE : View.GONE);
        btnNext.setVisibility(currentStep == 1 ? View.VISIBLE : View.GONE);
        btnSubmit.setVisibility(currentStep == 2 ? View.VISIBLE : View.GONE);
        showError(null);

        styleStepPill(tvStepInd1, currentStep == 1, currentStep > 1);
        styleStepPill(tvStepInd2, currentStep == 2, false);
    }

    private void styleStepPill(@NonNull TextView tv, boolean active, boolean done) {
        float d = getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(8f * d);
        if (active) {
            pill.setColor(requireContext().getColor(R.color.dokan_primary));
            tv.setBackground(pill);
            tv.setTextColor(requireContext().getColor(R.color.dokan_on_primary));
        } else if (done) {
            pill.setColor(requireContext().getColor(R.color.dokan_primary_soft));
            tv.setBackground(pill);
            tv.setTextColor(requireContext().getColor(R.color.dokan_primary_on_soft));
        } else {
            pill.setColor(android.graphics.Color.TRANSPARENT);
            tv.setBackground(pill);
            tv.setTextColor(requireContext().getColor(R.color.dokan_muted_on_soft));
        }
    }

    private boolean validateStep(int step) {
        showError(null);
        if (step == 1) {
            if (readText(etStoreName).length() < 2) {
                showError("Nama toko minimal 2 karakter.");
                return false;
            }
            if (readText(etOwnerName).length() < 2) {
                showError("Nama pemilik wajib diisi minimal 2 karakter.");
                return false;
            }
            String pin = readText(etSecurityPin);
            if (!pin.matches("\\d{4}")) {
                showError("PIN keamanan wajib tepat 4 digit angka.");
                return false;
            }
        } else if (step == 2) {
            if (readText(etRecoveryQuestion).length() < 4) {
                showError("Pertanyaan keamanan minimal 4 karakter.");
                return false;
            }
            if (readText(etRecoveryAnswer).length() < 2) {
                showError("Jawaban pemulihan minimal 2 karakter.");
                return false;
            }
        }
        return true;
    }

    private void submitSetup() {
        if (isBusy) return;
        String storeName = readText(etStoreName);
        String ownerName = readText(etOwnerName);
        String securityPin = readText(etSecurityPin);
        String question = readText(etRecoveryQuestion);
        String answer = readText(etRecoveryAnswer);
        boolean appLockEnabled = switchAppLock.isChecked();
        boolean biometricEnabled = appLockEnabled
                && switchBiometric.isChecked()
                && biometricAvailability == BiometricAuthHelper.Availability.READY;
        String plan = chipGroupPlan.getCheckedChipId() == R.id.chipPlanPro
                ? PosConstants.PlanType.PRO : PosConstants.PlanType.FREE;

        showError(null);
        isBusy = true;
        btnSubmit.setEnabled(false);
        btnRestore.setEnabled(false);
        btnSubmit.setText("Menyimpan toko...");

        viewModel.runIo(() -> {
            try {
                StoreEntity store = viewModel.getAuthRepo().completeSingleUserSetup(
                        storeName,
                        ownerName,
                        securityPin,
                        question,
                        answer,
                        plan,
                        appLockEnabled,
                        biometricEnabled);
                UserEntity owner = viewModel.getAuthRepo().getSingleOwnerAccount(store.storeId);

                // Transisi rute dilakukan segera pasca commit agar aman terhadap rotasi layar.
                viewModel.onStoreReadyAfterSetup(store, owner, appLockEnabled);
                mainHandler.post(() -> {
                    isBusy = false;
                    if (!isAdded() || getView() == null) return;
                    String msg = appLockEnabled
                            ? "Toko \"" + store.storeName + "\" siap digunakan! Silakan buka dengan PIN"
                                    + (biometricEnabled ? " atau sidik jari." : ".")
                            : "Toko \"" + store.storeName + "\" siap digunakan!";
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ASYNC,
                        "Gagal menyimpan setup toko: " + e.getMessage(), true);
                final String userMessage = (e instanceof PosValidationException
                        && e.getMessage() != null && !e.getMessage().trim().isEmpty())
                        ? e.getMessage()
                        : "Gagal membuka atau menyimpan database lokal. Tutup aplikasi lalu coba lagi.";
                mainHandler.post(() -> {
                    isBusy = false;
                    if (!isAdded() || getView() == null) return;
                    btnSubmit.setEnabled(true);
                    btnRestore.setEnabled(true);
                    btnSubmit.setText(R.string.setup_btn_finish);
                    showError(userMessage);
                });
            }
        });
    }

    private void onBackupFilePicked(@Nullable Uri uri) {
        if (uri == null || !isAdded() || isBusy) return;
        final Context appContext = requireContext().getApplicationContext();
        isBusy = true;
        btnRestore.setEnabled(false);
        btnSubmit.setEnabled(false);

        viewModel.runIo(() -> {
            try (InputStream in = appContext.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalStateException("File backup tidak dapat dibuka.");
                String rawJson = PosAppViewModel.readUtf8Bounded(in, PosAppViewModel.MAX_IMPORT_FILE_BYTES);
                LocalBackupService.BackupValidationSummary summary =
                        viewModel.getBackupService().validateBackupJson(rawJson);

                mainHandler.post(() -> {
                    isBusy = false;
                    if (!isAdded() || getView() == null) return;
                    btnRestore.setEnabled(true);
                    btnSubmit.setEnabled(true);
                    promptBackupPinAndRestore(rawJson, summary);
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    isBusy = false;
                    if (!isAdded() || getView() == null) return;
                    btnRestore.setEnabled(true);
                    btnSubmit.setEnabled(true);
                    showError("Gagal membaca backup: " + e.getMessage());
                });
            }
        });
    }

    private void promptBackupPinAndRestore(
            @NonNull String rawJson,
            @NonNull LocalBackupService.BackupValidationSummary summary) {
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        EditText etPin = new EditText(requireContext());
        etPin.setHint("Masukkan 4 digit PIN dari backup");
        etPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        float density = getResources().getDisplayMetrics().density;
        etPin.setMinHeight((int) (48 * density));
        int pad = (int) (16 * density);
        etPin.setPadding(pad, pad, pad, pad);

        activeDialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Pulihkan Backup Toko")
                .setMessage("Toko: " + summary.storeName
                        + "\nSkema: v" + summary.schemaVersion
                        + "\nProduk: " + summary.productCount
                        + " · Transaksi: " + summary.transactionCount
                        + "\n\nMasukkan PIN 4 digit milik file backup untuk melanjutkan:")
                .setView(etPin)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Pulihkan", (d, w) -> {
                    String pin = etPin.getText() != null ? etPin.getText().toString().trim() : "";
                    executeFreshRestore(rawJson, pin);
                })
                .show();
    }

    private void executeFreshRestore(@NonNull String rawJson, @NonNull String pin) {
        if (isBusy) return;
        showError(null);
        isBusy = true;
        btnRestore.setEnabled(false);
        btnSubmit.setEnabled(false);

        viewModel.runIo(() -> {
            try {
                LocalBackupService.BackupRestoreResult result =
                        viewModel.getBackupService().restoreBackupOnFreshDevice(rawJson, pin);
                viewModel.setAppLockEnabledInMemory(true);
                viewModel.onStoreReadyForLogin(result.store);
                mainHandler.post(() -> {
                    isBusy = false;
                    if (!isAdded() || getView() == null) return;
                    Toast.makeText(requireContext(),
                            "Backup \"" + result.store.storeName + "\" berhasil dipulihkan!",
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    isBusy = false;
                    if (!isAdded() || getView() == null) return;
                    btnRestore.setEnabled(true);
                    btnSubmit.setEnabled(true);
                    showError(e.getMessage());
                });
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        activeDialog = null;
    }

    private void showError(@Nullable String msg) {
        if (msg == null || msg.trim().isEmpty()) {
            tvSetupError.setVisibility(View.GONE);
        } else {
            tvSetupError.setText(msg);
            tvSetupError.setVisibility(View.VISIBLE);
        }
    }

    @NonNull
    private static String readText(@Nullable TextInputEditText edit) {
        return edit != null && edit.getText() != null ? edit.getText().toString().trim() : "";
    }
}
