package com.nata.pos.demo.ui.common;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.TorchState;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.Observer;
import androidx.camera.core.CameraState;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.common.InputImage;
import com.nata.pos.demo.R;

import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.BiConsumer;

public final class BarcodeSheet {
    private final Fragment host;
    private final ActivityResultLauncher<String> permission;
    private Session current;

    public BarcodeSheet(Fragment host) {
        this.host = host;
        permission = host.registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (current == null) return;
            if (granted) current.start();
            else current.fallback("Izin kamera belum diberikan. Ketik kode atau gunakan pemindai eksternal.");
        });
    }

    public void show(boolean checkout, BiConsumer<View, String> onCode, Consumer<View> configure) {
        if (current != null || !host.isAdded()) return;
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
                == PackageManager.PERMISSION_GRANTED) session.start();
        else permission.launch(Manifest.permission.CAMERA);
    }

    public void dismiss() {
        if (current != null) current.dialog.dismiss();
    }

    private final class Session {
        final BottomSheetDialog dialog = new BottomSheetDialog(host.requireContext(), R.style.Theme_Dokan_BottomSheetDialog);
        final View view = host.getLayoutInflater().inflate(R.layout.dialog_barcode_scanner, null, false);
        final PreviewView previewView = view.findViewById(R.id.cameraPreview);
        final TextView status = view.findViewById(R.id.tvScannerStatus);
        final TextView flash = view.findViewById(R.id.btnScannerFlash);
        final Executor main = ContextCompat.getMainExecutor(host.requireContext());
        final LifecycleOwner owner = host.getViewLifecycleOwner();
        final Observer<Integer> lampState = state -> flash.setText(state == TorchState.ON ? "Matikan lampu" : "Lampu");
        final Observer<CameraState> cameraState = state -> {
            if (active() && state.getError() != null) {
                fallback("Kamera tidak dapat dibuka. Ketik kode barcode.");
            }
        };
        final Consumer<String> onCode;
        ProcessCameraProvider provider;
        Preview preview;
        ImageAnalysis analysis;
        BarcodeScanner scanner;
        Camera camera;
        String lastCode;
        long lastSeen;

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
        }

        boolean active() {
            return current == this && dialog.isShowing() && host.getView() != null;
        }

        void start() {
            if (!active()) return;
            var future = ProcessCameraProvider.getInstance(host.requireContext());
            future.addListener(() -> {
                if (!active()) return;
                try {
                    provider = future.get();
                    CameraSelector lens = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                            ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA;
                    preview = new Preview.Builder().build();
                    preview.setSurfaceProvider(previewView.getSurfaceProvider());
                    analysis = new ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                    scanner = BarcodeScanning.getClient();
                    analysis.setAnalyzer(main, this::analyze);
                    camera = provider.bindToLifecycle(owner, lens, preview, analysis);
                    status.setText("Arahkan kamera ke satu barcode.");
                    if (camera.getCameraInfo().hasFlashUnit()) {
                        flash.setVisibility(View.VISIBLE);
                        camera.getCameraInfo().getTorchState().observe(owner, lampState);
                        flash.setOnClickListener(v -> {
                            boolean enable = !Integer.valueOf(TorchState.ON).equals(camera.getCameraInfo().getTorchState().getValue());
                            var change = camera.getCameraControl().enableTorch(enable);
                            change.addListener(() -> {
                                try { change.get(); }
                                catch (Exception ex) { status.setText("Lampu kamera tidak tersedia."); }
                            }, main);
                        });
                    }
                    camera.getCameraInfo().getCameraState().observe(owner, cameraState);
                } catch (Exception ex) {
                    fallback("Kamera tidak tersedia. Ketik kode atau gunakan pemindai eksternal.");
                }
            }, main);
        }

        @androidx.camera.core.ExperimentalGetImage
        void analyze(ImageProxy frame) {
            if (!active() || scanner == null || frame.getImage() == null) {
                frame.close();
                return;
            }
            try {
                InputImage image = InputImage.fromMediaImage(frame.getImage(), frame.getImageInfo().getRotationDegrees());
                scanner.process(image).addOnCompleteListener(main, result -> {
                    frame.close();
                    if (!active() || scanner == null ||
                            !owner.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
                    if (!result.isSuccessful()) {
                        fallback("Gagal membaca gambar. Ketik kode barcode.");
                        return;
                    }
                    long now = SystemClock.elapsedRealtime();
                    var codes = result.getResult();
                    if (codes.isEmpty()) {
                        if (now - lastSeen > 600) lastCode = null;
                        return;
                    }
                    if (codes.size() != 1) return;
                    String code = codes.get(0).getRawValue();
                    if (code == null || code.trim().isEmpty()) return;
                    lastSeen = now;
                    if (code.equals(lastCode)) return;
                    lastCode = code;
                    onCode.accept(code.trim());
                });
            } catch (RuntimeException ex) {
                frame.close();
                fallback("Kamera berhenti. Ketik kode barcode.");
            }
        }

        void fallback(String message) {
            release();
            flash.setVisibility(View.GONE);
            previewView.setVisibility(View.GONE);
            status.setText(message);
        }

        void release() {
            if (camera != null) {
                camera.getCameraInfo().getTorchState().removeObserver(lampState);
                camera.getCameraInfo().getCameraState().removeObserver(cameraState);
                camera = null;
            }
            if (analysis != null) analysis.clearAnalyzer();
            if (provider != null && preview != null && analysis != null) provider.unbind(preview, analysis);
            if (scanner != null) scanner.close();
            scanner = null;
        }
    }
}
