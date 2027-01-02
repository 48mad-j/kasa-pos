package com.nata.pos.demo.ui.common;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.demo.PosAppViewModel;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ReceiptPrinter {
    private static final UUID SERIAL_PORT = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final AtomicBoolean printing = new AtomicBoolean();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Fragment host;
    private final ActivityResultLauncher<String> permission;
    private Runnable pending;

    public ReceiptPrinter(Fragment host) {
        this.host = host;
        permission = host.registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            Runnable action = pending;
            pending = null;
            if (host.getView() == null) return;
            if (granted) {
                if (action != null) action.run();
            } else {
                message("Izinkan akses perangkat sekitar di pengaturan aplikasi untuk memakai printer.");
            }
        });
    }

    public void withAccess(Runnable action) {
        if (Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(host.requireContext(),
                Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
            action.run();
        } else if (pending == null) {
            pending = action;
            permission.launch(Manifest.permission.BLUETOOTH_CONNECT);
        }
    }

    @SuppressLint("MissingPermission")
    private static BluetoothAdapter adapter(Context context) throws IOException {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) throw new IOException("Perangkat ini tidak mendukung Bluetooth.");
        if (!adapter.isEnabled()) throw new IOException("Nyalakan Bluetooth, lalu coba lagi.");
        return adapter;
    }

    @SuppressLint("MissingPermission")
    public static List<String[]> paired(Context context) throws IOException {
        List<String[]> list = new ArrayList<>();
        java.util.Set<BluetoothDevice> bonded = adapter(context).getBondedDevices();
        if (bonded == null) return list;
        for (BluetoothDevice device : bonded) {
            if (device.getType() == BluetoothDevice.DEVICE_TYPE_LE) continue;
            String name = device.getName();
            list.add(new String[]{name == null ? "Perangkat Bluetooth" : name, device.getAddress()});
        }
        list.sort((a, b) -> a[0].compareToIgnoreCase(b[0]));
        return list;
    }

    public void send(View source, PosAppViewModel model, byte[] receipt) {
        Context context = source.getContext().getApplicationContext();
        withAccess(() -> {
            if (!source.isAttachedToWindow()) return;
            if (!printing.compareAndSet(false, true)) {
                message("Tunggu sampai pengiriman sebelumnya selesai.");
                return;
            }
            source.setEnabled(false);
            model.runIo(() -> {
                try {
                    String address = model.getDatabase().localSettingDao()
                            .getValue(PosConstants.LocalSettingKeys.SAVED_PRINTER_MAC);
                    if (address == null || !BluetoothAdapter.checkBluetoothAddress(address)) {
                        message("Pilih printer di Profil > Printer & Scan.");
                        return;
                    }
                    transfer(context, address, receipt);
                    message("Data struk terkirim ke printer.");
                } catch (SecurityException denied) {
                    message("Izinkan akses Bluetooth di pengaturan aplikasi.");
                } catch (IOException | RuntimeException error) {
                    KasaDiagnosticsLog.log(KasaDiagnosticsLog.Category.ASYNC, "Cetak gagal: " + error.getMessage(), true);
                    message("Gagal mencetak. Periksa daya, Bluetooth, dan pilihan printer.");
                } finally {
                    printing.set(false);
                    main.post(() -> source.setEnabled(true));
                }
            });
        });
    }

    @SuppressLint("MissingPermission")
    private void transfer(Context context, String address, byte[] receipt) throws IOException {
        BluetoothDevice device = adapter(context).getRemoteDevice(address);
        if (device.getBondState() != BluetoothDevice.BOND_BONDED) throw new IOException("Printer belum dipasangkan");
        try (BluetoothSocket socket = device.createRfcommSocketToServiceRecord(SERIAL_PORT)) {
            Runnable timeout = () -> {
                try { socket.close(); } catch (IOException ignored) {}
            };
            main.postDelayed(timeout, 15000);
            try {
                socket.connect();
                OutputStream stream = socket.getOutputStream();
                stream.write(receipt);
                stream.flush();
            } finally {
                main.removeCallbacks(timeout);
            }
        }
    }

    private void message(String text) {
        main.post(() -> {
            if (host.isAdded()) Toast.makeText(host.requireContext(), text, Toast.LENGTH_LONG).show();
        });
    }
}
