package com.nata.pos.demo.ui.common;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Helper penyimpanan media lokal persisten (Logo Toko, QRIS Statis, dan Foto Produk Opsional)
 * di penyimpanan privat aplikasi agar 100% offline, aman terhadap daur ulang RecyclerView,
 * dan cepat dimuat di luar Main UI Thread.
 */
public final class StoreMediaHelper {
    private static final int MAX_DIM_PX = 1024;
    private static final int PRODUCT_PHOTO_MAX_DIM_PX = 720;
    private static final String PRODUCT_MEDIA_DIR = "product_media";
    private static final Pattern PACKAGE_SIZE_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+(?:[.,]\\d+)?)\\s*(kg|gr|gram|g|ml|l|liter|oz)\\b");

    private static final class AsyncRuntime {
        static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
        static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
        static final LruCache<String, Bitmap> CACHE = createBitmapCache();

        private AsyncRuntime() {}
    }

    public interface ImageLoadCallback {
        void onResult(boolean loaded);
    }

    private StoreMediaHelper() {}

    @NonNull
    private static LruCache<String, Bitmap> createBitmapCache() {
        int maxKb = (int) Math.min(8L * 1024L, Runtime.getRuntime().maxMemory() / (1024L * 16L));
        int capacity = Math.max(1024, maxKb);
        return new LruCache<String, Bitmap>(capacity) {
            @Override
            protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
    }

    /** Menyalin & mengompresi gambar toko (logo/QRIS) ke penyimpanan privat aplikasi. */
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
        invalidateCacheForPath(outFile.getAbsolutePath());
        return outFile.getAbsolutePath();
    }

    /** Menyalin & mengompresi foto produk opsional ke penyimpanan privat {@code filesDir/product_media/}. */
    @NonNull
    public static String persistProductPhotoFromUri(
            @NonNull Context context,
            @NonNull Uri sourceUri,
            @NonNull String keyPrefix) throws Exception {
        File dir = new File(context.getFilesDir(), PRODUCT_MEDIA_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("Gagal membuat direktori foto produk.");
        }

        Bitmap decoded = decodeSampledFromUri(context, sourceUri, PRODUCT_PHOTO_MAX_DIM_PX);
        if (decoded == null) {
            throw new IllegalArgumentException("File foto produk tidak valid atau gagal dibaca.");
        }
        String safePrefix = keyPrefix.replaceAll("[^A-Za-z0-9_-]", "");
        if (safePrefix.isEmpty()) safePrefix = "prod";
        String uniqueName = safePrefix + "_" + System.currentTimeMillis();
        File tmpFile = new File(dir, uniqueName + ".tmp");
        File outFile = new File(dir, uniqueName + ".jpg");
        try (FileOutputStream out = new FileOutputStream(tmpFile)) {
            decoded.compress(Bitmap.CompressFormat.JPEG, 88, out);
            out.flush();
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
            throw e;
        } finally {
            decoded.recycle();
        }
        if (!tmpFile.renameTo(outFile)) {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
            throw new IllegalStateException("Gagal menyimpan foto produk.");
        }
        return outFile.getAbsolutePath();
    }

    /** Menghapus foto produk lama hanya jika benar berada di dalam direktori privat {@code product_media}. */
    public static void deleteProductPhotoQuietly(@NonNull Context context, @Nullable String photoPath) {
        if (photoPath == null || photoPath.trim().isEmpty()) return;
        invalidateCacheForPath(photoPath);
        try {
            File mediaDir = new File(context.getFilesDir(), PRODUCT_MEDIA_DIR).getCanonicalFile();
            File target = new File(photoPath).getCanonicalFile();
            if (target.getPath().startsWith(mediaDir.getPath() + File.separator) && target.isFile()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
        } catch (Exception ignored) {
            // Abaikan error pembersihan file agar tidak mengganggu transaksi utama
        }
    }

    /** Menghapus seluruh berkas media lokal (logo, QRIS, foto produk) saat reset toko lokal. */
    public static void clearAllLocalMedia(@NonNull Context context) {
        AsyncRuntime.CACHE.evictAll();
        deleteDirectoryContentsQuietly(new File(context.getFilesDir(), "store_media"));
        deleteDirectoryContentsQuietly(new File(context.getFilesDir(), PRODUCT_MEDIA_DIR));
    }

    public static void deleteDirectoryContentsQuietly(@NonNull File dir) {
        try {
            if (!dir.isDirectory()) return;
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (f.isFile()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Exception ignored) {
            // Abaikan kegagalan pembersihan berkas agar tidak menggagalkan reset
        }
    }

    /** Menghapus entri bitmap di cache memori untuk path tertentu agar gambar pengganti langsung dimuat ulang. */
    public static void invalidateCacheForPath(@Nullable String storedPath) {
        if (storedPath == null || storedPath.trim().isEmpty()) return;
        String prefix = storedPath.trim() + "@";
        for (String key : AsyncRuntime.CACHE.snapshot().keySet()) {
            if (key.startsWith(prefix)) {
                AsyncRuntime.CACHE.remove(key);
            }
        }
    }

    /**
     * Memuat foto produk secara asinkron dengan cache memori dan proteksi daur ulang RecyclerView
     * tanpa melakukan disk I/O di Main UI Thread.
     */
    public static void bindProductPhotoAsync(
            @NonNull ImageView targetView,
            @Nullable String storedPath,
            int maxDimPx,
            @Nullable ImageLoadCallback callback) {
        if (storedPath == null || storedPath.trim().isEmpty()) {
            targetView.setTag(null);
            targetView.setImageDrawable(null);
            if (callback != null) callback.onResult(false);
            return;
        }
        final String cleanPath = storedPath.trim();
        final String cacheKey = cleanPath + "@" + maxDimPx;
        targetView.setTag(cacheKey);

        Bitmap cached = AsyncRuntime.CACHE.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            targetView.setImageBitmap(cached);
            if (callback != null) callback.onResult(true);
            return;
        }

        targetView.setImageDrawable(null);
        Context appContext = targetView.getContext().getApplicationContext();
        AsyncRuntime.EXECUTOR.execute(() -> {
            Bitmap loaded = loadStoredBitmap(appContext, cleanPath, maxDimPx);
            if (loaded != null) {
                AsyncRuntime.CACHE.put(cacheKey, loaded);
            }
            AsyncRuntime.MAIN_HANDLER.post(() -> {
                if (!cacheKey.equals(targetView.getTag())) {
                    return;
                }
                if (loaded != null && !loaded.isRecycled()) {
                    targetView.setImageBitmap(loaded);
                    if (callback != null) callback.onResult(true);
                } else {
                    targetView.setImageDrawable(null);
                    if (callback != null) callback.onResult(false);
                }
            });
        });
    }

    /**
     * Mengekstrak ukuran kemasan nyata yang sudah tertulis di nama produk (mis. "1 kg", "600 ml", "1 L").
     * Tidak pernah mengarang ukuran/berat apabila tidak tertulis di nama produk.
     */
    @Nullable
    public static String extractPackageSizeCue(@Nullable String productName) {
        if (productName == null || productName.trim().isEmpty()) return null;
        Matcher m = PACKAGE_SIZE_PATTERN.matcher(productName);
        if (!m.find()) return null;
        String number = m.group(1);
        String rawUnit = m.group(2);
        if (number == null || rawUnit == null) return null;
        String normalizedUnit;
        String lower = rawUnit.toLowerCase(Locale.ROOT);
        if ("l".equals(lower) || "liter".equals(lower)) {
            normalizedUnit = "L";
        } else if ("gram".equals(lower) || "gr".equals(lower)) {
            normalizedUnit = "g";
        } else {
            normalizedUnit = lower;
        }
        return number + " " + normalizedUnit;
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
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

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
    public static Bitmap decodeSampledFromUri(@NonNull Context context, @NonNull Uri uri, int maxDimPx)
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
