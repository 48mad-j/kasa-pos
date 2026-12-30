package com.nata.pos.demo.ui.auth;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.repository.AuthRepository;
import com.nata.pos.demo.MainActivity;
import com.nata.pos.demo.PosAppViewModel;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;

/**
 * Layar kunci 1 user: verifikasi PIN 4 digit (lockout 30 detik setelah 5x salah),
 * buka kunci Sidik Jari (BiometricPrompt), dan pemulihan PIN offline inline.
 */
public class PinLoginFragment extends Fragment {
    private static final String STATE_AUTO_PROMPTED = "biometric_auto_prompted";

    private PosAppViewModel viewModel;

    private TextView tvStoreMonogram;
    private TextView tvStoreName;
    private TextView tvOwnerSubtitle;
    private TextView tvLockHint;
    private TextView tvSelectedUserLabel;
    private LinearLayout containerAttemptsMeter;
    private TextView tvLoginStatus;
    private TextView tvPlanPill;
    private View progressLoading;
    private MaterialButton btnBiometricUnlock;
    private View[] pinDots;
    private View keypadContainer;

    private View loginPinPanel;
    private View loginRecoveryPanel;
    private TextView tvRecQuestionLabel;
    private TextInputEditText etInlineRecAnswer;
    private TextInputEditText etInlineRecNewPin;
    private TextView tvInlineRecError;
    private View btnInlineRecSubmit;

    @Nullable private UserEntity ownerUser;
    @Nullable private String currentStoreId;
    @NonNull private String currentStoreName = "KASA POS";
    private final StringBuilder pinBuffer = new StringBuilder(4);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int lockoutSecondsRemaining = 0;
    private boolean isVerifying = false;
    private boolean isSubmittingRecovery = false;
    private boolean canUseBiometric = false;
    private boolean hasAutoPromptedBiometric = false;

    private final Runnable lockoutTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isAdded()) return;
            lockoutSecondsRemaining--;
            if (lockoutSecondsRemaining > 0) {
                showStatus("Terlalu banyak percobaan salah. Keypad dikunci " + lockoutSecondsRemaining + " detik.");
                mainHandler.postDelayed(this, 1000L);
            } else {
                lockoutSecondsRemaining = 0;
                if (ownerUser != null) {
                    ownerUser.failedAttempts = 0;
                    ownerUser.lockedUntil = null;
                }
                renderAttemptsMeter();
                setKeypadEnabled(true);
                showStatus(null);
            }
        }
    };

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_pin_login, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (savedInstanceState != null) {
            hasAutoPromptedBiometric = savedInstanceState.getBoolean(STATE_AUTO_PROMPTED, false);
        }
        viewModel = new ViewModelProvider(requireActivity()).get(PosAppViewModel.class);

        View header = view.findViewById(R.id.loginHeader);
        int baseTop = header.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(header, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), baseTop + sys.top, v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });

        tvStoreMonogram = view.findViewById(R.id.tvLoginStoreMonogram);
        tvStoreName = view.findViewById(R.id.tvLoginStoreName);
        tvOwnerSubtitle = view.findViewById(R.id.tvLoginOwnerSubtitle);
        tvLockHint = view.findViewById(R.id.tvLoginLockHint);
        tvSelectedUserLabel = view.findViewById(R.id.tvSelectedUserLabel);
        containerAttemptsMeter = view.findViewById(R.id.containerAttemptsMeter);
        tvLoginStatus = view.findViewById(R.id.tvLoginStatus);
        tvPlanPill = view.findViewById(R.id.tvLoginPlanPill);
        progressLoading = view.findViewById(R.id.progressLoginLoading);
        btnBiometricUnlock = view.findViewById(R.id.btnBiometricUnlock);
        keypadContainer = view.findViewById(R.id.keypadContainer);
        pinDots = new View[]{
            view.findViewById(R.id.pinDot1),
            view.findViewById(R.id.pinDot2),
            view.findViewById(R.id.pinDot3),
            view.findViewById(R.id.pinDot4)
        };

        loginPinPanel = view.findViewById(R.id.loginPinPanel);
        loginRecoveryPanel = view.findViewById(R.id.loginRecoveryPanel);
        tvRecQuestionLabel = view.findViewById(R.id.tvRecQuestionLabel);
        etInlineRecAnswer = view.findViewById(R.id.etInlineRecAnswer);
        etInlineRecNewPin = view.findViewById(R.id.etInlineRecNewPin);
        tvInlineRecError = view.findViewById(R.id.tvInlineRecError);
        btnInlineRecSubmit = view.findViewById(R.id.btnInlineRecSubmit);

        bindKeypad(view);
        btnBiometricUnlock.setOnClickListener(v -> promptBiometricUnlock());
        view.findViewById(R.id.btnForgotMasterPin).setOnClickListener(v -> openInlineRecovery());
        view.findViewById(R.id.btnBackToPin).setOnClickListener(v -> showRecoveryMode(false));
        btnInlineRecSubmit.setOnClickListener(v -> submitInlineRecovery());

        loadStoreAndOwner();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_AUTO_PROMPTED, hasAutoPromptedBiometric);
    }

    private void bindKeypad(@NonNull View root) {
        int[] digitIds = {
            R.id.btnPin0, R.id.btnPin1, R.id.btnPin2, R.id.btnPin3, R.id.btnPin4,
            R.id.btnPin5, R.id.btnPin6, R.id.btnPin7, R.id.btnPin8, R.id.btnPin9
        };
        for (int i = 0; i < digitIds.length; i++) {
            final String digit = String.valueOf(i);
            root.findViewById(digitIds[i]).setOnClickListener(v -> appendDigit(digit));
        }
        root.findViewById(R.id.btnPinClear).setOnClickListener(v -> clearPin());
        root.findViewById(R.id.btnPinBackspace).setOnClickListener(v -> backspaceDigit());
    }

    private void loadStoreAndOwner() {
        if (progressLoading != null) progressLoading.setVisibility(View.VISIBLE);
        viewModel.runIo(() -> {
            StoreEntity store = viewModel.getDatabase().storeDao().getPrimaryStore();
            if (store == null) {
                viewModel.onStoreResetCompleted();
                return;
            }
            UserEntity owner = viewModel.getAuthRepo().getSingleOwnerAccount(store.storeId);
            boolean bioPref = viewModel.getAuthRepo().isBiometricEnabled();

            mainHandler.post(() -> {
                if (!isAdded() || getView() == null) return;
                currentStoreId = store.storeId;
                currentStoreName = store.storeName;
                if (progressLoading != null) progressLoading.setVisibility(View.GONE);
                tvStoreName.setText(store.storeName);
                tvStoreMonogram.setText(MainActivity.extractInitials(store.storeName));
                String planLabel = PosConstants.PlanType.PRO.equals(store.planType) ? "Plan Pro" : "Plan Free";
                tvPlanPill.setText("Offline (" + planLabel + ") · 1 Perangkat");

                ownerUser = owner;
                canUseBiometric = bioPref
                        && BiometricAuthHelper.checkAvailability(requireContext())
                                == BiometricAuthHelper.Availability.READY;
                btnBiometricUnlock.setVisibility(canUseBiometric ? View.VISIBLE : View.GONE);
                tvLockHint.setText(canUseBiometric
                        ? "Masukkan 4 digit PIN atau gunakan sidik jari"
                        : "Masukkan 4 digit PIN keamanan");

                if (ownerUser != null) {
                    tvOwnerSubtitle.setText("Pemilik · " + ownerUser.fullName);
                    applyOwnerLockState(ownerUser);
                    if (canUseBiometric && !hasAutoPromptedBiometric && lockoutSecondsRemaining == 0) {
                        hasAutoPromptedBiometric = true;
                        mainHandler.postDelayed(this::promptBiometricUnlock, 220L);
                    }
                } else {
                    tvOwnerSubtitle.setText("Akun toko tidak ditemukan");
                    setKeypadEnabled(false);
                    btnBiometricUnlock.setVisibility(View.GONE);
                    showStatus("Belum ada akun aktif. Pulihkan backup atau reset toko.");
                }
            });
        });
    }

    private void applyOwnerLockState(@NonNull UserEntity owner) {
        clearPin();
        stopLockoutCountdown();
        tvSelectedUserLabel.setText("Masukkan 4 digit PIN");
        renderAttemptsMeter();
        int remaining = viewModel.getAuthRepo().getRemainingLockoutSeconds(owner);
        if (remaining > 0) {
            startLockoutCountdown(remaining);
        } else {
            setKeypadEnabled(true);
            showStatus(null);
        }
    }

    private void promptBiometricUnlock() {
        if (!isAdded() || getView() == null || !canUseBiometric || isVerifying || currentStoreId == null) {
            return;
        }
        BiometricAuthHelper.authenticate(
                this,
                "Buka " + currentStoreName,
                "Sentuh sensor sidik jari untuk masuk ke aplikasi",
                new BiometricAuthHelper.Callback() {
                    @Override
                    public void onAuthenticated() {
                        completeBiometricUnlock();
                    }

                    @Override
                    public void onFailedAttempt() {
                        if (!isAdded() || getView() == null) return;
                        showStatus("Sidik jari tidak cocok. Coba lagi atau masukkan PIN.");
                    }

                    @Override
                    public void onFallbackOrCancelled(@Nullable String errorMessage) {
                        if (!isAdded() || getView() == null) return;
                        if (errorMessage != null && !errorMessage.trim().isEmpty()) {
                            showStatus(errorMessage);
                        }
                    }
                });
    }

    private void completeBiometricUnlock() {
        final String storeId = currentStoreId;
        if (storeId == null || isVerifying) return;
        isVerifying = true;
        setKeypadEnabled(false);
        btnBiometricUnlock.setEnabled(false);

        viewModel.runIo(() -> {
            AuthRepository.PinLoginResult result = viewModel.getAuthRepo().unlockWithBiometric(storeId);
            if (result.success && result.user != null && result.store != null) {
                KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                        "Buka kunci sidik jari berhasil: " + result.user.fullName, false);
                viewModel.onLoginSuccess(result.user, result.store);
                mainHandler.post(() -> {
                    isVerifying = false;
                    if (!isAdded() || getView() == null) return;
                    clearPin();
                    btnBiometricUnlock.setEnabled(true);
                });
                return;
            }
            mainHandler.post(() -> {
                isVerifying = false;
                if (!isAdded() || getView() == null) return;
                setKeypadEnabled(lockoutSecondsRemaining == 0);
                btnBiometricUnlock.setEnabled(true);
                showStatus(result.message);
            });
        });
    }

    private void renderAttemptsMeter() {
        if (containerAttemptsMeter == null) return;
        containerAttemptsMeter.removeAllViews();
        int failed = ownerUser != null ? Math.max(0, ownerUser.failedAttempts) : 0;
        int max = PosConstants.MAX_FAILED_PIN_ATTEMPTS;
        int left = Math.max(0, max - failed);
        containerAttemptsMeter.setContentDescription("Sisa " + left + " dari " + max + " percobaan PIN");
        float d = getResources().getDisplayMetrics().density;
        int size = (int) (8 * d);
        int gap = (int) (4 * d);
        for (int i = 0; i < max; i++) {
            View pip = new View(requireContext());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            if (i > 0) lp.setMarginStart(gap);
            pip.setLayoutParams(lp);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(requireContext().getColor(
                    i < failed ? R.color.dokan_danger : R.color.dokan_success));
            pip.setBackground(dot);
            containerAttemptsMeter.addView(pip);
        }
    }

    private void appendDigit(@NonNull String digit) {
        if (ownerUser == null || isVerifying || lockoutSecondsRemaining > 0) return;
        if (pinBuffer.length() >= PosConstants.PIN_LENGTH) return;
        pinBuffer.append(digit);
        updateDots();

        if (pinBuffer.length() == PosConstants.PIN_LENGTH) {
            verifyCurrentPin();
        }
    }

    private void backspaceDigit() {
        if (isVerifying || pinBuffer.length() == 0) return;
        pinBuffer.deleteCharAt(pinBuffer.length() - 1);
        updateDots();
    }

    private void clearPin() {
        pinBuffer.setLength(0);
        updateDots();
    }

    private void updateDots() {
        int len = pinBuffer.length();
        for (int i = 0; i < pinDots.length; i++) {
            pinDots[i].setBackgroundResource(
                    i < len ? R.drawable.bg_pin_dot_filled : R.drawable.bg_pin_dot_empty);
        }
    }

    private void verifyCurrentPin() {
        final UserEntity user = ownerUser;
        if (user == null || isVerifying) return;
        final String enteredPin = pinBuffer.toString();
        isVerifying = true;
        setKeypadEnabled(false);
        btnBiometricUnlock.setEnabled(false);

        viewModel.runIo(() -> {
            AuthRepository.PinLoginResult result =
                    viewModel.getAuthRepo().verifyPinLogin(user.userId, enteredPin);
            if (result.success && result.user != null && result.store != null) {
                KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                        "Buka kunci PIN berhasil: " + result.user.fullName, false);
                viewModel.onLoginSuccess(result.user, result.store);
                mainHandler.post(() -> {
                    isVerifying = false;
                    if (!isAdded() || getView() == null) return;
                    clearPin();
                    btnBiometricUnlock.setEnabled(true);
                });
                return;
            }
            mainHandler.post(() -> {
                isVerifying = false;
                if (!isAdded() || getView() == null) return;
                clearPin();
                btnBiometricUnlock.setEnabled(true);
                if (result.failureReason == AuthRepository.PinLoginFailureReason.LOCKED_OUT
                        && result.remainingLockoutSeconds > 0) {
                    user.failedAttempts = PosConstants.MAX_FAILED_PIN_ATTEMPTS;
                    if (result.lockedUntil != null) {
                        user.lockedUntil = result.lockedUntil.toString();
                    }
                    renderAttemptsMeter();
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                            "Keypad terkunci 30 dtk: " + user.fullName, true);
                    startLockoutCountdown(result.remainingLockoutSeconds);
                } else {
                    if (result.failureReason == AuthRepository.PinLoginFailureReason.WRONG_PIN) {
                        user.failedAttempts = PosConstants.MAX_FAILED_PIN_ATTEMPTS - result.remainingAttempts;
                        user.lockedUntil = null;
                    }
                    renderAttemptsMeter();
                    setKeypadEnabled(true);
                    showStatus(result.message);
                }
            });
        });
    }

    private void startLockoutCountdown(int seconds) {
        stopLockoutCountdown();
        lockoutSecondsRemaining = seconds;
        setKeypadEnabled(false);
        showStatus("Terlalu banyak percobaan salah. Keypad dikunci " + lockoutSecondsRemaining + " detik.");
        mainHandler.postDelayed(lockoutTickRunnable, 1000L);
    }

    private void stopLockoutCountdown() {
        mainHandler.removeCallbacks(lockoutTickRunnable);
        lockoutSecondsRemaining = 0;
    }

    private void setKeypadEnabled(boolean enabled) {
        setEnabledRecursive(keypadContainer, enabled);
    }

    private void setEnabledRecursive(@NonNull View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                setEnabledRecursive(vg.getChildAt(i), enabled);
            }
        }
    }

    private void showStatus(@Nullable String msg) {
        if (msg == null || msg.trim().isEmpty()) {
            tvLoginStatus.setVisibility(View.GONE);
        } else {
            tvLoginStatus.setText(msg);
            tvLoginStatus.setVisibility(View.VISIBLE);
        }
    }

    private void showRecoveryMode(boolean open) {
        loginPinPanel.setVisibility(open ? View.GONE : View.VISIBLE);
        loginRecoveryPanel.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open && tvInlineRecError != null) {
            tvInlineRecError.setVisibility(View.GONE);
        }
    }

    private void openInlineRecovery() {
        if (isVerifying) return;
        viewModel.runIo(() -> {
            StoreEntity store = viewModel.getDatabase().storeDao().getPrimaryStore();
            String question = viewModel.getDatabase().localSettingDao()
                    .getValue(PosConstants.LocalSettingKeys.RECOVERY_QUESTION);
            if (store == null) return;
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null) return;
                currentStoreId = store.storeId;
                if (question == null || question.trim().isEmpty()) {
                    Toast.makeText(requireContext(),
                            "Pertanyaan pemulihan belum disetel pada perangkat ini.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                tvRecQuestionLabel.setText("Pertanyaan: " + question);
                etInlineRecAnswer.setText("");
                etInlineRecNewPin.setText("");
                showRecoveryMode(true);
            });
        });
    }

    private void submitInlineRecovery() {
        if (currentStoreId == null || isSubmittingRecovery) return;
        String ans = etInlineRecAnswer.getText() != null ? etInlineRecAnswer.getText().toString().trim() : "";
        String newPin = etInlineRecNewPin.getText() != null ? etInlineRecNewPin.getText().toString().trim() : "";
        tvInlineRecError.setVisibility(View.GONE);

        if (ans.isEmpty()) {
            tvInlineRecError.setText("Masukkan jawaban pemulihan.");
            tvInlineRecError.setVisibility(View.VISIBLE);
            return;
        }
        if (!newPin.matches("\\d{4}")) {
            tvInlineRecError.setText("PIN baru wajib tepat 4 digit angka.");
            tvInlineRecError.setVisibility(View.VISIBLE);
            return;
        }

        isSubmittingRecovery = true;
        if (btnInlineRecSubmit != null) btnInlineRecSubmit.setEnabled(false);
        final String sid = currentStoreId;
        viewModel.runIo(() -> {
            try {
                boolean ok = viewModel.getAuthRepo().resetMasterPinWithRecovery(sid, ans, newPin);
                mainHandler.post(() -> {
                    isSubmittingRecovery = false;
                    if (!isAdded() || getView() == null) return;
                    if (btnInlineRecSubmit != null) btnInlineRecSubmit.setEnabled(true);
                    if (ok) {
                        Toast.makeText(requireContext(),
                                "PIN keamanan berhasil diperbarui! Silakan buka dengan PIN baru.",
                                Toast.LENGTH_LONG).show();
                        showRecoveryMode(false);
                        loadStoreAndOwner();
                    } else {
                        tvInlineRecError.setText("Jawaban pemulihan tidak cocok.");
                        tvInlineRecError.setVisibility(View.VISIBLE);
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    isSubmittingRecovery = false;
                    if (!isAdded() || getView() == null) return;
                    if (btnInlineRecSubmit != null) btnInlineRecSubmit.setEnabled(true);
                    tvInlineRecError.setText(e.getMessage());
                    tvInlineRecError.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        stopLockoutCountdown();
    }
}
