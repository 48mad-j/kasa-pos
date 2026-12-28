package com.nata.pos.demo.ui.common;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Helper penyimpanan media lokal persisten (Logo Toko & QRIS Statis) di {@code filesDir/store_media/}
 * agar gambar tetap dapat dibaca 100% offline setelah aplikasi restart tanpa bergantung izin URI sementara SAF.
 */
public final class StoreMediaHelper {
    private static final int MAX_DIM_PX = 1024;

    private StoreMediaHelper() {}

    /** Menyalin & mengompresi gambar yang dipilih pengguna ke penyimpanan privat aplikasi. */
    @NonNull
    public static String persistImageFromUri(
            @NonNull Context context,
            @NonNull Uri sourceUri,
            @NonNull String targetKey) throws Exception {
        File dir = new File(context.getFilesDir(), "store_media");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("Gagal membuat direktori penyimpanan media toko.");
        }

        Bitmap decoded = decodeSampledFromUri(context, sourceUri, MAX_DIM_PX);
        if (decoded == null) {
            throw new IllegalArgumentException("File gambar tidak valid atau gagal dibaca.");
        }
        File tmpFile = new File(dir, targetKey + "_" + System.currentTimeMillis() + ".tmp");
        File outFile = new File(dir, targetKey + ".png");
        try (FileOutputStream out = new FileOutputStream(tmpFile)) {
            decoded.compress(Bitmap.CompressFormat.PNG, 95, out);
            out.flush();
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
            throw e;
        } finally {
            decoded.recycle();
        }
        if (outFile.exists() && !outFile.delete()) {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
            throw new IllegalStateException("Gagal memperbarui file media toko.");
        }
        if (!tmpFile.renameTo(outFile)) {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
            throw new IllegalStateException("Gagal menyelesaikan penyimpanan media toko.");
        }
        return outFile.getAbsolutePath();
    }

    /** Kunci cache yang menyertakan timestamp modifikasi agar gambar pengganti selalu dimuat ulang. */
    @Nullable
    public static String getMediaVersionKey(@Nullable String storedPath) {
        if (storedPath == null || storedPath.trim().isEmpty()) return null;
        File file = new File(storedPath);
        if (file.exists() && file.isFile()) {
            return storedPath + ":" + file.lastModified() + ":" + file.length();
        }
        return storedPath;
    }

    /** Memuat bitmap dari path file lokal (atau fallback URI bila legacy) secara aman. */
    @Nullable
    public static Bitmap loadStoredBitmap(
            @NonNull Context context,
            @Nullable String storedPath,
            int maxDimPx) {
        if (storedPath == null || storedPath.trim().isEmpty()) return null;
        try {
            File file = new File(storedPath);
            if (file.exists() && file.isFile()) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);

                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx);
                return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            }
            if (storedPath.startsWith("content://") || storedPath.startsWith("file://")) {
                return decodeSampledFromUri(context, Uri.parse(storedPath), maxDimPx);
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    @Nullable
    private static Bitmap decodeSampledFromUri(@NonNull Context context, @NonNull Uri uri, int maxDimPx)
            throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx);
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            return BitmapFactory.decodeStream(in, null, opts);
        }
    }

    private static int calculateInSampleSize(int w, int h, int maxDim) {
        int inSample = 1;
        while ((w / inSample) > maxDim || (h / inSample) > maxDim) {
            inSample *= 2;
        }
        return Math.max(1, inSample);
    }
}
