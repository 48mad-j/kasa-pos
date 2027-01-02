package com.nata.pos.demo.ui.common;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Movie;
import android.graphics.drawable.Animatable2;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RawRes;
import androidx.appcompat.widget.AppCompatImageView;

import com.nata.pos.demo.R;

import java.io.InputStream;
import java.util.concurrent.Executor;

/**
 * Pemutar GIF native untuk layar loading awal KASA POS:
 * - API 28+: memakai {@link ImageDecoder} + {@link AnimatedImageDrawable} (1 kali putar, akselerasi hardware)
 * - API 26-27: fallback {@link Movie} berbasis frame tanpa dependensi pihak ketiga
 * - Mematuhi preferensi sistem reduce-motion ({@code ANIMATOR_DURATION_SCALE == 0}) dan failsafe timeout
 */
@SuppressWarnings("deprecation")
public class SplashGifView extends AppCompatImageView {
    private static final float GIF_ASPECT_RATIO = 640f / 360f;
    private static final int MAX_WIDTH_DP = 460;
    private static final long FAILSAFE_EXTRA_MS = 500L;
    private static final long REDUCED_MOTION_HOLD_MS = 350L;

    @Nullable private AnimatedImageDrawable animatedDrawable;
    @Nullable private Animatable2.AnimationCallback animCallback;
    @Nullable private Movie legacyMovie;
    private long legacyStartUptimeMs = 0L;
    private int legacyDurationMs = 3000;
    private boolean legacyFinished = false;

    private boolean finishedNotified = false;
    private boolean released = false;
    @Nullable private Runnable onFinishedCallback;
    @Nullable private Runnable failsafeRunnable;

    public SplashGifView(@NonNull Context context) {
        super(context);
    }

    public SplashGifView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public SplashGifView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxPx = Math.round(MAX_WIDTH_DP * getResources().getDisplayMetrics().density);
        int availW = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? maxPx
                : MeasureSpec.getSize(widthMeasureSpec);
        int availH = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE
                : MeasureSpec.getSize(heightMeasureSpec);

        int[] fitted = computeFitDimensions(640, 360, Math.min(availW, maxPx), availH);
        setMeasuredDimension(
                resolveSize(fitted[0], widthMeasureSpec),
                resolveSize(fitted[1], heightMeasureSpec));
    }

    /** Menghitung dimensi terukur presisi sesuai rasio aspek GIF agar tidak terdistorsi atau pecah. */
    @NonNull
    public static int[] computeFitDimensions(int srcWidth, int srcHeight, int maxWidth, int maxHeight) {
        int safeW = Math.max(1, maxWidth);
        int safeH = Math.max(1, maxHeight);
        float ratio = (srcWidth > 0 && srcHeight > 0)
                ? (srcWidth / (float) srcHeight)
                : GIF_ASPECT_RATIO;

        int targetW = safeW;
        int targetH = Math.max(1, Math.round(targetW / ratio));
        if (targetH > safeH) {
            targetH = safeH;
            targetW = Math.max(1, Math.round(targetH * ratio));
        }
        return new int[]{targetW, targetH};
    }

    /** Memutar berkas GIF dari {@code res/raw} tepat 1 kali siklus lalu memanggil {@code onFinished}. */
    public void playRawGifOnce(
            @RawRes int rawResId,
            long expectedDurationMs,
            @NonNull Executor ioExecutor,
            @NonNull Runnable onFinished) {
        stopAndRelease();
        released = false;
        finishedNotified = false;
        onFinishedCallback = onFinished;

        if (isSystemAnimationDisabled(getContext())) {
            showFallbackStaticLogo();
            failsafeRunnable = this::notifyFinishedOnce;
            postDelayed(failsafeRunnable, REDUCED_MOTION_HOLD_MS);
            return;
        }

        long safeDuration = Math.max(800L, expectedDurationMs);
        failsafeRunnable = this::notifyFinishedOnce;
        postDelayed(failsafeRunnable, safeDuration + FAILSAFE_EXTRA_MS);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ioExecutor.execute(() -> {
                Drawable decoded = null;
                try {
                    ImageDecoder.Source source = ImageDecoder.createSource(getResources(), rawResId);
                    decoded = ImageDecoder.decodeDrawable(source);
                } catch (Throwable ignored) {
                    decoded = null;
                }
                final Drawable finalDrawable = decoded;
                post(() -> {
                    if (released) return;
                    if (finalDrawable instanceof AnimatedImageDrawable) {
                        AnimatedImageDrawable anim = (AnimatedImageDrawable) finalDrawable;
                        anim.setRepeatCount(0);
                        animCallback = new Animatable2.AnimationCallback() {
                            @Override
                            public void onAnimationEnd(Drawable drawable) {
                                post(SplashGifView.this::notifyFinishedOnce);
                            }
                        };
                        anim.registerAnimationCallback(animCallback);
                        animatedDrawable = anim;
                        setScaleType(ScaleType.FIT_CENTER);
                        setImageDrawable(anim);
                        anim.start();
                    } else if (finalDrawable != null) {
                        setScaleType(ScaleType.FIT_CENTER);
                        setImageDrawable(finalDrawable);
                        notifyFinishedOnce();
                    } else {
                        showFallbackStaticLogo();
                        notifyFinishedOnce();
                    }
                });
            });
        } else {
            ioExecutor.execute(() -> {
                Movie movie = null;
                try (InputStream in = getResources().openRawResource(rawResId)) {
                    movie = Movie.decodeStream(in);
                } catch (Throwable ignored) {
                    movie = null;
                }
                final Movie decodedMovie = movie;
                post(() -> {
                    if (released) return;
                    if (decodedMovie != null && decodedMovie.width() > 0 && decodedMovie.height() > 0) {
                        setLayerType(LAYER_TYPE_SOFTWARE, null);
                        legacyMovie = decodedMovie;
                        legacyDurationMs = decodedMovie.duration() > 0
                                ? decodedMovie.duration()
                                : (int) safeDuration;
                        legacyStartUptimeMs = SystemClock.uptimeMillis();
                        legacyFinished = false;
                        setImageDrawable(null);
                        invalidate();
                    } else {
                        showFallbackStaticLogo();
                        notifyFinishedOnce();
                    }
                });
            });
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (legacyMovie != null) {
            int vw = getWidth();
            int vh = getHeight();
            int mw = legacyMovie.width();
            int mh = legacyMovie.height();
            if (vw > 0 && vh > 0 && mw > 0 && mh > 0) {
                long elapsed = SystemClock.uptimeMillis() - legacyStartUptimeMs;
                int frameTime;
                if (elapsed >= legacyDurationMs) {
                    frameTime = Math.max(0, legacyDurationMs - 1);
                    if (!legacyFinished) {
                        legacyFinished = true;
                        post(this::notifyFinishedOnce);
                    }
                } else {
                    frameTime = (int) Math.max(0L, elapsed);
                }
                legacyMovie.setTime(frameTime);
                float scale = Math.min(vw / (float) mw, vh / (float) mh);
                float dx = (vw - mw * scale) / 2f;
                float dy = (vh - mh * scale) / 2f;
                canvas.save();
                canvas.translate(dx, dy);
                canvas.scale(scale, scale);
                legacyMovie.draw(canvas, 0f, 0f);
                canvas.restore();
                if (!legacyFinished && !released) {
                    postInvalidateOnAnimation();
                }
            }
            return;
        }
        super.onDraw(canvas);
    }

    public void stopAndRelease() {
        released = true;
        if (failsafeRunnable != null) {
            removeCallbacks(failsafeRunnable);
            failsafeRunnable = null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && animatedDrawable != null) {
            if (animCallback != null) {
                animatedDrawable.unregisterAnimationCallback(animCallback);
                animCallback = null;
            }
            animatedDrawable.stop();
            animatedDrawable = null;
        }
        legacyMovie = null;
        onFinishedCallback = null;
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAndRelease();
        super.onDetachedFromWindow();
    }

    private void showFallbackStaticLogo() {
        setScaleType(ScaleType.FIT_CENTER);
        setImageResource(R.drawable.ic_kasa_logo_mark);
    }

    private void notifyFinishedOnce() {
        if (released || finishedNotified) return;
        finishedNotified = true;
        if (failsafeRunnable != null) {
            removeCallbacks(failsafeRunnable);
            failsafeRunnable = null;
        }
        Runnable cb = onFinishedCallback;
        onFinishedCallback = null;
        if (cb != null) {
            cb.run();
        }
    }

    private static boolean isSystemAnimationDisabled(@NonNull Context context) {
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f);
            return scale <= 0.0f;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
