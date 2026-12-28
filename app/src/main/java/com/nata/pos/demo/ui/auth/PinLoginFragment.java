package com.nata.pos.demo.ui.auth;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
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
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.UserEntity;
import com.nata.pos.core.data.repository.AuthRepository;
import com.nata.pos.demo.MainActivity;
import com.nata.pos.demo.PosAppViewModel;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.KasaDiagnosticsLog;

import java.util.ArrayList;
import java.util.List;

/**
 * Modul 1 (#01-#02): Autentikasi PIN Master & Kasir (Gaya Onboarding Dokan).
 * Segmented Toggle Master / Kasir, 4 kotak indikator PIN bulat datar, keypad angka flat 1dp,
 * lockout 5x percobaan selama 30 detik, dan pemulihan PIN Master secara inline.
 */
public class PinLoginFragment extends Fragment {
    private PosAppViewModel viewModel;

    private TextView tvStoreMonogram;
    private TextView tvStoreName;
    private TextView tvRoleScopeTitle;
    private TextView tvRoleScopeDesc;
    private TextView tvSelectedUserLabel;
    private LinearLayout containerAttemptsMeter;
    private TextView tvLoginStatus;
    private TextView tvPlanPill;
    private View progressLoading;
    @Nullable private MaterialButton btnRoleMaster;
    @Nullable private MaterialButton btnRoleKasir;
    @Nullable private View scrollAccountCards;
    private LinearLayout containerAccountCards;
    private View[] pinDots;
    private View keypadContainer;

    private View loginPinPanel;
    private View loginRecoveryPanel;
    private TextView tvRecQuestionLabel;
    private TextInputEditText etInlineRecAnswer;
    private TextInputEditText etInlineRecNewPin;
    private TextView tvInlineRecError;
    private View btnInlineRecSubmit;

    private final List<UserEntity> activeUsers = new ArrayList<>();
    private String selectedRoleTab = PosConstants.UserRole.MASTER;
    @Nullable private UserEntity selectedUser;
    @Nullable private String currentStoreId;
    private final StringBuilder pinBuffer = new StringBuilder(4);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int lockoutSecondsRemaining = 0;
    private boolean isVerifying = false;
    private boolean isSubmittingRecovery = false;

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
                if (selectedUser != null) {
                    selectedUser.failedAttempts = 0;
                    selectedUser.lockedUntil = null;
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
        tvRoleScopeTitle = view.findViewById(R.id.tvLoginRoleScopeTitle);
        tvRoleScopeDesc = view.findViewById(R.id.tvLoginRoleScopeDesc);
        tvSelectedUserLabel = view.findViewById(R.id.tvSelectedUserLabel);
        containerAttemptsMeter = view.findViewById(R.id.containerAttemptsMeter);
        tvLoginStatus = view.findViewById(R.id.tvLoginStatus);
        tvPlanPill = view.findViewById(R.id.tvLoginPlanPill);
        progressLoading = view.findViewById(R.id.progressLoginLoading);
        btnRoleMaster = view.findViewById(R.id.btnRoleMaster);
        btnRoleKasir = view.findViewById(R.id.btnRoleKasir);
        scrollAccountCards = view.findViewById(R.id.scrollAccountCards);
        containerAccountCards = view.findViewById(R.id.containerAccountCards);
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

        if (btnRoleMaster != null) {
            btnRoleMaster.setOnClickListener(v -> selectRoleTab(PosConstants.UserRole.MASTER));
        }
        if (btnRoleKasir != null) {
            btnRoleKasir.setOnClickListener(v -> selectRoleTab(PosConstants.UserRole.KASIR));
        }

        bindKeypad(view);
        view.findViewById(R.id.btnForgotMasterPin).setOnClickListener(v -> openInlineRecovery());
        view.findViewById(R.id.btnBackToPin).setOnClickListener(v -> showRecoveryMode(false));
        btnInlineRecSubmit.setOnClickListener(v -> submitInlineRecovery());

        loadStoreAndUsers();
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

    private void loadStoreAndUsers() {
        if (progressLoading != null) progressLoading.setVisibility(View.VISIBLE);
        viewModel.runIo(() -> {
            StoreEntity store = viewModel.getDatabase().storeDao().getPrimaryStore();
            if (store == null) {
                viewModel.onStoreResetCompleted();
                return;
            }
            List<UserEntity> users = viewModel.getDatabase().userDao().getActiveForStore(store.storeId);
            mainHandler.post(() -> {
                if (!isAdded() || getView() == null) return;
                currentStoreId = store.storeId;
                if (progressLoading != null) progressLoading.setVisibility(View.GONE);
                tvStoreName.setText(store.storeName);
                tvStoreMonogram.setText(MainActivity.extractInitials(store.storeName));
                String planLabel = PosConstants.PlanType.PRO.equals(store.planType) ? "Plan Pro" : "Plan Free";
                tvPlanPill.setText("Offline (" + planLabel + ") · 1 Perangkat");
                activeUsers.clear();
                activeUsers.addAll(users);

                if (selectedUser != null) {
                    UserEntity refreshed = null;
                    for (UserEntity u : activeUsers) {
                        if (u.userId.equals(selectedUser.userId)) {
                            refreshed = u;
                            break;
                        }
                    }
                    selectedUser = refreshed;
                }
                if (selectedUser == null && !activeUsers.isEmpty()) {
                    selectedUser = findFirstByRole(selectedRoleTab);
                    if (selectedUser == null) {
                        selectedUser = activeUsers.get(0);
                    }
                }
                if (selectedUser != null) {
                    selectedRoleTab = PosConstants.UserRole.MASTER.equals(selectedUser.role)
                            ? PosConstants.UserRole.MASTER
                            : PosConstants.UserRole.KASIR;
                }
                renderRoleSegmentedUi();
                renderAccountAvatarCards();
                if (selectedUser != null) {
                    applySelectedUserState(selectedUser);
                } else {
                    setKeypadEnabled(false);
                    showStatus("Belum ada akun aktif. Hubungi Master atau pulihkan backup.");
                }
            });
        });
    }

    @Nullable
    private UserEntity findFirstByRole(@NonNull String role) {
        for (UserEntity u : activeUsers) {
            if (role.equals(u.role)) return u;
        }
        return null;
    }

    @NonNull
    private List<UserEntity> getUsersForRole(@NonNull String role) {
        List<UserEntity> list = new ArrayList<>();
        for (UserEntity u : activeUsers) {
            if (role.equals(u.role)) list.add(u);
        }
        return list;
    }

    private void selectRoleTab(@NonNull String role) {
        if (isVerifying) return;
        selectedRoleTab = role;
        showRecoveryMode(false);
        List<UserEntity> roleUsers = getUsersForRole(role);
        renderRoleSegmentedUi();
        if (roleUsers.isEmpty()) {
            selectedUser = null;
            renderAccountAvatarCards();
            clearPin();
            stopLockoutCountdown();
            setKeypadEnabled(false);
            tvSelectedUserLabel.setText(PosConstants.UserRole.KASIR.equals(role)
                    ? "Belum ada akun Kasir" : "Akun Master tidak ditemukan");
            tvRoleScopeTitle.setText("Hak akses Kasir (dibatasi)");
            tvRoleScopeDesc.setText("Belum ada akun kasir aktif. Login sebagai Master lalu tambahkan di Profil > Akun Kasir.");
            showStatus("Belum ada akun Kasir aktif pada toko ini.");
            return;
        }
        if (selectedUser == null || !role.equals(selectedUser.role)) {
            selectedUser = roleUsers.get(0);
        }
        renderAccountAvatarCards();
        applySelectedUserState(selectedUser);
    }

    private void renderRoleSegmentedUi() {
        if (btnRoleMaster == null || btnRoleKasir == null) return;
        int activeBg = requireContext().getColor(R.color.dokan_primary);
        int activeFg = requireContext().getColor(R.color.dokan_on_primary);
        int inactiveFg = requireContext().getColor(R.color.dokan_muted_on_soft);
        boolean isMasterTab = PosConstants.UserRole.MASTER.equals(selectedRoleTab);

        if (isMasterTab) {
            btnRoleMaster.setBackgroundTintList(ColorStateList.valueOf(activeBg));
            btnRoleMaster.setTextColor(activeFg);
            btnRoleKasir.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
            btnRoleKasir.setTextColor(inactiveFg);
        } else {
            btnRoleKasir.setBackgroundTintList(ColorStateList.valueOf(activeBg));
            btnRoleKasir.setTextColor(activeFg);
            btnRoleMaster.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
            btnRoleMaster.setTextColor(inactiveFg);
        }
    }

    private void renderAccountAvatarCards() {
        containerAccountCards.removeAllViews();
        List<UserEntity> roleUsers = getUsersForRole(selectedRoleTab);
        boolean showPicker = roleUsers.size() > 1;
        if (scrollAccountCards != null) {
            scrollAccountCards.setVisibility(showPicker ? View.VISIBLE : View.GONE);
        }
        if (!showPicker) return;

        float d = getResources().getDisplayMetrics().density;
        boolean verticalStack = containerAccountCards.getOrientation() == LinearLayout.VERTICAL;

        for (int i = 0; i < roleUsers.size(); i++) {
            UserEntity user = roleUsers.get(i);
            boolean isMaster = PosConstants.UserRole.MASTER.equals(user.role);
            boolean isSelected = selectedUser != null && user.userId.equals(selectedUser.userId);

            MaterialCardView card = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams lp;
            if (verticalStack) {
                lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.topMargin = (int) (8 * d);
            } else {
                lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.setMarginStart((int) (8 * d));
            }
            card.setLayoutParams(lp);
            card.setMinimumHeight((int) (48 * d));
            card.setRadius(10f * d);
            card.setCardElevation(0f);
            card.setClickable(true);
            card.setFocusable(true);
            card.setContentDescription("Pilih akun " + user.fullName + ", peran " + (isMaster ? "Master" : "Kasir"));
            card.setCardBackgroundColor(requireContext().getColor(
                    isSelected ? R.color.dokan_primary_soft : R.color.dokan_panel));
            card.setStrokeWidth((int) ((isSelected ? 1.5f : 1f) * d));
            card.setStrokeColor(requireContext().getColor(
                    isSelected ? R.color.dokan_primary : R.color.dokan_border));

            LinearLayout inner = new LinearLayout(requireContext());
            inner.setOrientation(LinearLayout.HORIZONTAL);
            inner.setGravity(Gravity.CENTER_VERTICAL);
            int padH = (int) (12 * d);
            int padV = (int) (8 * d);
            inner.setPadding(padH, padV, padH, padV);

            TextView avatar = new TextView(requireContext());
            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams((int) (28 * d), (int) (28 * d));
            avatar.setLayoutParams(avLp);
            avatar.setGravity(Gravity.CENTER);
            avatar.setText(MainActivity.extractInitials(user.fullName));
            avatar.setTextSize(11f);
            avatar.setTypeface(null, Typeface.BOLD);
            avatar.setTextColor(requireContext().getColor(
                    isSelected ? R.color.dokan_on_primary : R.color.dokan_primary));
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(requireContext().getColor(
                    isSelected ? R.color.dokan_primary : R.color.dokan_primary_soft));
            avatar.setBackground(circle);

            TextView tvName = new TextView(requireContext());
            LinearLayout.LayoutParams txtLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            txtLp.setMarginStart((int) (8 * d));
            tvName.setLayoutParams(txtLp);
            tvName.setText(user.fullName);
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setTextSize(13f);
            tvName.setTypeface(null, Typeface.BOLD);
            tvName.setTextColor(requireContext().getColor(
                    isSelected ? R.color.dokan_primary : R.color.dokan_text));

            inner.addView(avatar);
            inner.addView(tvName);
            card.addView(inner);

            card.setOnClickListener(v -> {
                if (isVerifying) return;
                selectedUser = user;
                showRecoveryMode(false);
                renderAccountAvatarCards();
                applySelectedUserState(user);
            });
            containerAccountCards.addView(card);
        }
    }

    private void applySelectedUserState(@NonNull UserEntity user) {
        clearPin();
        stopLockoutCountdown();
        boolean isMaster = PosConstants.UserRole.MASTER.equals(user.role);
        tvSelectedUserLabel.setText("PIN " + user.fullName + " (" + (isMaster ? "Master" : "Kasir") + ")");
        if (isMaster) {
            tvRoleScopeTitle.setText("Hak akses Master (penuh)");
            tvRoleScopeDesc.setText("4 tab aktif: Kasir, Barang, Riwayat + Void, dan Profil.");
        } else {
            tvRoleScopeTitle.setText("Hak akses Kasir (dibatasi)");
            tvRoleScopeDesc.setText("3 tab aktif: Kasir, Barang, dan Riwayat baca-saja tanpa Void dan Profil.");
        }

        renderAttemptsMeter();
        int remaining = viewModel.getAuthRepo().getRemainingLockoutSeconds(user);
        if (remaining > 0) {
            startLockoutCountdown(remaining);
        } else {
            setKeypadEnabled(true);
            showStatus(null);
        }
    }

    private void renderAttemptsMeter() {
        if (containerAttemptsMeter == null) return;
        containerAttemptsMeter.removeAllViews();
        int failed = selectedUser != null ? Math.max(0, selectedUser.failedAttempts) : 0;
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
        if (selectedUser == null || isVerifying || lockoutSecondsRemaining > 0) return;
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
        final UserEntity user = selectedUser;
        if (user == null || isVerifying) return;
        final String enteredPin = pinBuffer.toString();
        isVerifying = true;
        setKeypadEnabled(false);
        setRoleSelectionEnabled(false);

        viewModel.runIo(() -> {
            AuthRepository.PinLoginResult result =
                    viewModel.getAuthRepo().verifyPinLogin(user.userId, enteredPin);
            if (result.success && result.user != null && result.store != null) {
                KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                        "Login berhasil: " + result.user.fullName + " (" + result.user.role + ")", false);
                viewModel.onLoginSuccess(result.user, result.store);
                mainHandler.post(() -> {
                    isVerifying = false;
                    if (!isAdded() || getView() == null) return;
                    clearPin();
                    setRoleSelectionEnabled(true);
                });
                return;
            }
            mainHandler.post(() -> {
                isVerifying = false;
                if (!isAdded() || getView() == null) return;
                setRoleSelectionEnabled(true);
                clearPin();
                if (result.failureReason == AuthRepository.PinLoginFailureReason.LOCKED_OUT
                        && result.remainingLockoutSeconds > 0) {
                    user.failedAttempts = PosConstants.MAX_FAILED_PIN_ATTEMPTS;
                    if (result.lockedUntil != null) {
                        user.lockedUntil = result.lockedUntil.toString();
                    }
                    renderAttemptsMeter();
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ACTION,
                            "Akun terkunci 30 dtk: " + user.fullName, true);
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

    private void setRoleSelectionEnabled(boolean enabled) {
        if (btnRoleMaster != null) btnRoleMaster.setEnabled(enabled);
        if (btnRoleKasir != null) btnRoleKasir.setEnabled(enabled);
        if (containerAccountCards != null) setEnabledRecursive(containerAccountCards, enabled);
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
            tvInlineRecError.setText("PIN Master baru wajib tepat 4 digit angka.");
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
                                "PIN Master berhasil diperbarui! Silakan masuk dengan PIN baru.",
                                Toast.LENGTH_LONG).show();
                        showRecoveryMode(false);
                        loadStoreAndUsers();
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
