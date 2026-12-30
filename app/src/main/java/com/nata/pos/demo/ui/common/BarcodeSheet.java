package com.nata.pos.demo.ui.common;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Size;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraState;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.Preview;
import androidx.camera.core.TorchState;
import androidx.camera.core.ZoomState;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.Observer;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;
import com.nata.pos.demo.R;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Pemindai barcode CameraX + ML Kit dengan:
 * - Autofokus tengah otomatis + refocus berkala bila barcode belum terbaca
 * - Tap-to-focus pada area kamera dengan indikator lingkaran fokus
 * - Zoom cepat (1.5x / 2x / 1x) agar barcode kecil di botol/kemasan terbaca tajam dari 10-20 cm
 * - Resolusi analisis 1280x720 di background thread
 * - Prioritas barcode retail 1D (EAN/UPC/Code128) bila kemasan memiliki QR promo bersebelahan
 */
public final class BarcodeSheet {
    private static final float[] ZOOM_STEPS = {1.5f, 2.0f, 1.0f};
    private static final long AUTO_REFOCUS_INTERVAL_MS = 2_400L;
    private static final long SAME_CODE_COOLDOWN_MS = 1_400L;

    private final Fragment host;
    private final ActivityResultLauncher<String> permission;
    private Session current;

    public BarcodeSheet(Fragment host) {
        this.host = host;
        permission = host.registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (current == null) return;
            if (granted) current.start();
            else current.fallback("Izin kamera belum diberikan. Ketik kode barcode di bawah atau pakai pemindai eksternal.");
        });
    }

    public void show(boolean checkout, BiConsumer<View, String> onCode, Consumer<View> configure) {
        if (current != null || !host.isAdded() || host.getView() == null) return;
        Session session = new Session(onCode);
        current = session;
        session.view.findViewById(R.id.scannerCart).setVisibility(checkout ? View.VISIBLE : View.GONE);
        configure.accept(session.view);
        session.dialog.setOnDismissListener(d -> {
            session.release();
            if (current == session) current = null;
        });
        session.dialog.show();
        session.dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        if (ContextCompat.checkSelfPermission(host.requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            session.start();
        } else {
            permission.launch(Manifest.permission.CAMERA);
        }
    }

    public void dismiss() {
        Session closing = current;
        if (closing != null) {
            // Detach immediately so rapid reopen after dismiss is never dropped while Dialog dispatches async onDismiss.
            current = null;
            closing.release();
            if (closing.dialog.isShowing()) {
                closing.dialog.dismiss();
            }
        }
    }

    /**
     * Memilih barcode terbaik dari 1 frame kamera:
     * memprioritaskan barcode produk 1D (EAN-13, EAN-8, UPC, Code128, dll.) di atas QR promo,
     * lalu memilih yang paling dekat dengan pusat bingkai bidik.
     */
    @Nullable
    static Barcode pickBestBarcode(@NonNull List<Barcode> barcodes, int frameWidth, int frameHeight) {
        Barcode best = null;
        boolean bestIsProduct1d = false;
        double bestDistSq = Double.MAX_VALUE;
        double cx = frameWidth * 0.5;
        double cy = frameHeight * 0.5;

        for (Barcode b : barcodes) {
            String raw = b.getRawValue();
            if (raw == null || raw.trim().isEmpty()) continue;
            boolean is1d = isRetail1dFormat(b.getFormat());
            double distSq = distanceSqToCenter(b.getBoundingBox(), cx, cy);

            if (best == null
                    || (is1d && !bestIsProduct1d)
                    || (is1d == bestIsProduct1d && distSq < bestDistSq)) {
                best = b;
                bestIsProduct1d = is1d;
                bestDistSq = distSq;
            }
        }
        return best;
    }

    public static boolean isRetail1dFormat(int format) {
        return format == Barcode.FORMAT_EAN_13
                || format == Barcode.FORMAT_EAN_8
                || format == Barcode.FORMAT_UPC_A
                || format == Barcode.FORMAT_UPC_E
                || format == Barcode.FORMAT_CODE_128
                || format == Barcode.FORMAT_CODE_39
                || format == Barcode.FORMAT_CODE_93
                || format == Barcode.FORMAT_ITF
                || format == Barcode.FORMAT_CODABAR;
    }

    private static double distanceSqToCenter(@Nullable Rect box, double cx, double cy) {
        if (box == null) return Double.MAX_VALUE * 0.5;
        double dx = box.exactCenterX() - cx;
        double dy = box.exactCenterY() - cy;
        return dx * dx + dy * dy;
    }

    private final class Session {
        final BottomSheetDialog dialog = new BottomSheetDialog(host.requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        final View view = host.getLayoutInflater().inflate(R.layout.dialog_barcode_scanner, null, false);
        final View previewContainer = view.findViewById(R.id.panelScannerPreview);
        final PreviewView previewView = view.findViewById(R.id.cameraPreview);
        final View focusRing = view.findViewById(R.id.viewScannerFocusRing);
        final TextView status = view.findViewById(R.id.tvScannerStatus);
        final TextView btnZoom = view.findViewById(R.id.btnScannerZoom);
        final TextView flash = view.findViewById(R.id.btnScannerFlash);
        final Executor main = ContextCompat.getMainExecutor(host.requireContext());
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final LifecycleOwner owner = host.getViewLifecycleOwner();
        final Observer<Integer> lampState = state -> flash.setText(state == TorchState.ON ? "Matikan" : "Lampu");
        final Observer<CameraState> cameraState = state -> {
            if (active() && state.getError() != null) {
                fallback("Kamera tidak dapat dibuka. Ketik kode barcode di bawah.");
            }
        };
        final Consumer<String> onCode;

        ExecutorService analysisExecutor;
        ProcessCameraProvider provider;
        Preview preview;
        ImageAnalysis analysis;
        BarcodeScanner scanner;
        Camera camera;
        String lastCode;
        long lastSeenMs;
        long lastDeliveredMs;
        int zoomStepIndex = 0;

        final Runnable hideFocusRingRunnable = () -> {
            if (focusRing != null) focusRing.setVisibility(View.GONE);
        };

        final Runnable periodicRefocusRunnable = new Runnable() {
            @Override
            public void run() {
                if (!active() || camera == null) return;
                long now = SystemClock.elapsedRealtime();
                if (now - lastSeenMs > 1_200L) {
                    focusAtPoint(previewView.getWidth() * 0.5f, previewView.getHeight() * 0.5f, false);
                }
                mainHandler.postDelayed(this, AUTO_REFOCUS_INTERVAL_MS);
            }
        };

        @SuppressLint("ClickableViewAccessibility")
        Session(BiConsumer<View, String> handler) {
            this.onCode = code -> handler.accept(view, code);
            dialog.setContentView(view);
            view.findViewById(R.id.btnCloseScanner).setOnClickListener(v -> dismiss());
            EditText input = view.findViewById(R.id.etScannerBarcode);
            Runnable submit = () -> {
                String code = input.getText().toString().trim();
                if (code.isEmpty()) {
                    input.setError("Isi kode barcode");
                    return;
                }
                input.setText("");
                onCode.accept(code);
            };
            view.findViewById(R.id.btnScannerSubmit).setOnClickListener(v -> submit.run());
            input.setOnEditorActionListener((v, action, key) -> {
                if (action == EditorInfo.IME_ACTION_DONE || (key != null && key.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    if (key == null || key.getAction() == KeyEvent.ACTION_DOWN) submit.run();
                    return true;
                }
                return false;
            });

            previewView.setOnTouchListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_UP && camera != null) {
                    focusAtPoint(event.getX(), event.getY(), true);
                    v.performClick();
                    return true;
                }
                return event.getAction() == MotionEvent.ACTION_DOWN;
            });
        }

        boolean active() {
            return current == this && dialog.isShowing() && host.getView() != null;
        }

        @androidx.annotation.OptIn(markerClass = androidx.camera.core.ExperimentalGetImage.class)
        void start() {
            if (!active()) return;
            var future = ProcessCameraProvider.getInstance(host.requireContext());
            future.addListener(() -> {
                if (!active()) return;
                try {
                    provider = future.get();
                    CameraSelector lens = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                            ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA;

                    ResolutionSelector resSelector = new ResolutionSelector.Builder()
                            .setResolutionStrategy(new ResolutionStrategy(
                                    new Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                            .build();

                    preview = new Preview.Builder()
                            .setResolutionSelector(resSelector)
                            .build();
                    preview.setSurfaceProvider(previewView.getSurfaceProvider());

                    analysis = new ImageAnalysis.Builder()
                            .setResolutionSelector(resSelector)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build();

                    BarcodeScannerOptions options = new BarcodeScannerOptions.Builder()
                            .setBarcodeFormats(
                                    Barcode.FORMAT_EAN_13,
                                    Barcode.FORMAT_EAN_8,
                                    Barcode.FORMAT_UPC_A,
                                    Barcode.FORMAT_UPC_E,
                                    Barcode.FORMAT_CODE_128,
                                    Barcode.FORMAT_CODE_39,
                                    Barcode.FORMAT_CODE_93,
                                    Barcode.FORMAT_ITF,
                                    Barcode.FORMAT_CODABAR,
                                    Barcode.FORMAT_QR_CODE)
                            .build();
                    scanner = BarcodeScanning.getClient(options);
                    analysisExecutor = Executors.newSingleThreadExecutor();
                    analysis.setAnalyzer(analysisExecutor, this::analyze);

                    camera = provider.bindToLifecycle(owner, lens, preview, analysis);
                    status.setText("Arahkan barcode ke kotak (jarak 10-20 cm). Ketuk kamera untuk fokus.");

                    setupZoomControl();
                    if (camera.getCameraInfo().hasFlashUnit()) {
                        flash.setVisibility(View.VISIBLE);
                        camera.getCameraInfo().getTorchState().observe(owner, lampState);
                        flash.setOnClickListener(v -> {
                            boolean enable = !Integer.valueOf(TorchState.ON)
                                    .equals(camera.getCameraInfo().getTorchState().getValue());
                            var change = camera.getCameraControl().enableTorch(enable);
                            change.addListener(() -> {
                                try {
                                    change.get();
                                } catch (Exception ex) {
                                    status.setText("Lampu kamera tidak tersedia.");
                                }
                            }, main);
                        });
                    }
                    camera.getCameraInfo().getCameraState().observe(owner, cameraState);

                    previewView.post(() -> {
                        if (!active()) return;
                        focusAtPoint(previewView.getWidth() * 0.5f, previewView.getHeight() * 0.5f, false);
                        mainHandler.removeCallbacks(periodicRefocusRunnable);
                        mainHandler.postDelayed(periodicRefocusRunnable, AUTO_REFOCUS_INTERVAL_MS);
                    });
                } catch (Exception ex) {
                    fallback("Kamera tidak tersedia. Ketik kode barcode di bawah atau pakai pemindai eksternal.");
                }
            }, main);
        }

        private void setupZoomControl() {
            if (camera == null || btnZoom == null) return;
            ZoomState zoomState = camera.getCameraInfo().getZoomState().getValue();
            if (zoomState == null || zoomState.getMaxZoomRatio() < 1.5f) {
                btnZoom.setVisibility(View.GONE);
                return;
            }
            float maxZoom = zoomState.getMaxZoomRatio();
            float minZoom = zoomState.getMinZoomRatio();
            btnZoom.setVisibility(View.VISIBLE);
            zoomStepIndex = 0; // Mulai dari 1.5x agar barcode kecil di botol tajam dari jarak fokus normal
            applyZoomRatio(Math.min(maxZoom, Math.max(minZoom, ZOOM_STEPS[zoomStepIndex])));

            btnZoom.setOnClickListener(v -> {
                if (camera == null) return;
                zoomStepIndex = (zoomStepIndex + 1) % ZOOM_STEPS.length;
                ZoomState zs = camera.getCameraInfo().getZoomState().getValue();
                float maxZ = zs != null ? zs.getMaxZoomRatio() : 2.0f;
                float minZ = zs != null ? zs.getMinZoomRatio() : 1.0f;
                float target = Math.min(maxZ, Math.max(minZ, ZOOM_STEPS[zoomStepIndex]));
                applyZoomRatio(target);
                focusAtPoint(previewView.getWidth() * 0.5f, previewView.getHeight() * 0.5f, false);
            });
        }

        private void applyZoomRatio(float ratio) {
            if (camera == null) return;
            camera.getCameraControl().setZoomRatio(ratio);
            if (btnZoom != null) {
                String label = Math.abs(ratio - Math.round(ratio)) < 0.05f
                        ? ("Zoom " + Math.round(ratio) + "x")
                        : String.format(java.util.Locale.US, "Zoom %.1fx", ratio);
                btnZoom.setText(label);
            }
        }

        private void focusAtPoint(float x, float y, boolean showVisualRing) {
            if (camera == null || previewView.getWidth() <= 0 || previewView.getHeight() <= 0) return;
            try {
                MeteringPoint point = previewView.getMeteringPointFactory().createPoint(x, y);
                FocusMeteringAction action = new FocusMeteringAction.Builder(
                        point, FocusMeteringAction.FLAG_AF | FocusMeteringAction.FLAG_AE)
                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                        .build();
                camera.getCameraControl().startFocusAndMetering(action);
                if (showVisualRing && focusRing != null) {
                    float half = focusRing.getWidth() > 0
                            ? focusRing.getWidth() * 0.5f
                            : (28f * previewView.getResources().getDisplayMetrics().density);
                    focusRing.setX(Math.max(0f, Math.min(previewView.getWidth() - half * 2f, x - half)));
                    focusRing.setY(Math.max(0f, Math.min(previewView.getHeight() - half * 2f, y - half)));
                    focusRing.setVisibility(View.VISIBLE);
                    mainHandler.removeCallbacks(hideFocusRingRunnable);
                    mainHandler.postDelayed(hideFocusRingRunnable, 750L);
                }
            } catch (Exception ignored) {
                // Abaikan jika lensa perangkat tidak mendukung titik fokus manual
            }
        }

        @androidx.camera.core.ExperimentalGetImage
        void analyze(ImageProxy frame) {
            if (!active() || scanner == null || frame.getImage() == null) {
                frame.close();
                return;
            }
            final int frameW = frame.getWidth();
            final int frameH = frame.getHeight();
            try {
                InputImage image = InputImage.fromMediaImage(
                        frame.getImage(), frame.getImageInfo().getRotationDegrees());
                scanner.process(image).addOnCompleteListener(main, result -> {
                    frame.close();
                    if (!active() || scanner == null
                            || !owner.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
                        return;
                    }
                    if (!result.isSuccessful()) {
                        return;
                    }
                    long now = SystemClock.elapsedRealtime();
                    List<Barcode> codes = result.getResult();
                    if (codes == null || codes.isEmpty()) {
                        if (now - lastSeenMs > 600L) lastCode = null;
                        return;
                    }
                    Barcode chosen = pickBestBarcode(codes, frameW, frameH);
                    if (chosen == null || chosen.getRawValue() == null) return;
                    String code = chosen.getRawValue().trim();
                    if (code.isEmpty()) return;

                    lastSeenMs = now;
                    if (code.equals(lastCode) && (now - lastDeliveredMs) < SAME_CODE_COOLDOWN_MS) {
                        return;
                    }
                    lastCode = code;
                    lastDeliveredMs = now;
                    onCode.accept(code);
                });
            } catch (RuntimeException ex) {
                frame.close();
                fallback("Kamera berhenti. Ketik kode barcode di bawah.");
            }
        }

        void fallback(String message) {
            release();
            flash.setVisibility(View.GONE);
            if (btnZoom != null) btnZoom.setVisibility(View.GONE);
            if (previewContainer != null) previewContainer.setVisibility(View.GONE);
            status.setText(message);
        }

        void release() {
            mainHandler.removeCallbacks(periodicRefocusRunnable);
            mainHandler.removeCallbacks(hideFocusRingRunnable);
            if (camera != null) {
                camera.getCameraInfo().getTorchState().removeObserver(lampState);
                camera.getCameraInfo().getCameraState().removeObserver(cameraState);
                camera = null;
            }
            if (analysis != null) analysis.clearAnalyzer();
            if (provider != null && preview != null && analysis != null) {
                provider.unbind(preview, analysis);
            }
            if (scanner != null) scanner.close();
            scanner = null;
            if (analysisExecutor != null) {
                analysisExecutor.shutdownNow();
                analysisExecutor = null;
            }
        }
    }
}
