package com.nata.pos.demo.ui.common;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import com.nata.pos.demo.R;

/**
 * Overlay spotlight interaktif dengan lubang sorotan (EVEN_ODD path), kursor penunjuk animasi
 * terbatas (tanpa loop tanpa henti), dan kartu tooltip yang otomatis menghindari area sorotan
 * serta system bar insets di ponsel maupun tablet.
 */
public class SpotlightTourOverlayView extends FrameLayout {

    public interface InteractionListener {
        void onTargetTapped();
        void onEscapePressed();
    }

    public enum PlacementSide {
        CENTER,
        BELOW,
        ABOVE,
        LEFT,
        RIGHT
    }

    public static final class CardPlacement {
        public final float left;
        public final float top;
        @NonNull public final PlacementSide side;

        public CardPlacement(float left, float top, @NonNull PlacementSide side) {
            this.left = left;
            this.top = top;
            this.side = side;
        }
    }

    public static final class CursorAnchor {
        public final float tipX;
        public final float tipY;
        public final boolean pointRight;

        public CursorAnchor(float tipX, float tipY, boolean pointRight) {
            this.tipX = tipX;
            this.tipY = tipY;
            this.pointRight = pointRight;
        }
    }

    private static final long GLIDE_DURATION_MS = 300L;
    private static final long NUDGE_DURATION_MS = 560L;

    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tapRipplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path scrimPath = new Path();
    private final Path cursorPath = new Path();
    private final RectF startSpotRect = new RectF();
    private final RectF targetSpotRect = new RectF();
    private final RectF currentSpotRect = new RectF();
    private final RectF ringRect = new RectF();
    private final RectF hintPillRect = new RectF();

    private float density = 1f;
    private float spotPaddingPx;
    private float spotRadiusPx;
    private float cardMarginPx;
    private float cardGapPx;
    private float maxCardWidthPx;

    private int safeLeft;
    private int safeTop;
    private int safeRight;
    private int safeBottom;

    private boolean hasTarget = false;
    @Nullable private String emptyZoneHint;
    private float startCursorX;
    private float startCursorY;
    private float targetCursorX;
    private float targetCursorY;
    private float currentCursorX;
    private float currentCursorY;
    private boolean cursorPointsRight = false;
    private float nudgeProgress = 0f;
    private boolean showingNudge = false;

    @Nullable private ValueAnimator glideAnimator;
    @Nullable private ValueAnimator nudgeAnimator;
    @Nullable private View tooltipCard;
    @Nullable private InteractionListener listener;

    private float touchDownX;
    private float touchDownY;

    public SpotlightTourOverlayView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public SpotlightTourOverlayView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SpotlightTourOverlayView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        setWillNotDraw(false);
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);

        density = context.getResources().getDisplayMetrics().density;
        spotPaddingPx = 6f * density;
        spotRadiusPx = 12f * density;
        cardMarginPx = 16f * density;
        cardGapPx = 20f * density;
        maxCardWidthPx = 388f * density;

        int scrimColor = ContextCompat.getColor(context, R.color.dokan_scrim);
        int accentRing = ContextCompat.getColor(context, R.color.dokan_scanner_accent);
        int primaryColor = ContextCompat.getColor(context, R.color.dokan_primary);
        int panelColor = ContextCompat.getColor(context, R.color.dokan_panel);
        int textColor = ContextCompat.getColor(context, R.color.dokan_text);
        int borderColor = ContextCompat.getColor(context, R.color.dokan_border);

        // Sedikit lebih pekat dari scrim dialog agar area sorotan langsung menonjol.
        int alphaBoostedScrim = (0xC2 << 24) | (scrimColor & 0x00FFFFFF);
        scrimPaint.setColor(alphaBoostedScrim);
        scrimPaint.setStyle(Paint.Style.FILL);

        ringPaint.setColor(accentRing);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(2.5f * density);

        ringOuterPaint.setColor(panelColor);
        ringOuterPaint.setAlpha(180);
        ringOuterPaint.setStyle(Paint.Style.STROKE);
        ringOuterPaint.setStrokeWidth(1f * density);

        tapRipplePaint.setColor(accentRing);
        tapRipplePaint.setStyle(Paint.Style.STROKE);
        tapRipplePaint.setStrokeWidth(2f * density);

        cursorFillPaint.setColor(primaryColor);
        cursorFillPaint.setStyle(Paint.Style.FILL);

        cursorStrokePaint.setColor(panelColor);
        cursorStrokePaint.setStyle(Paint.Style.STROKE);
        cursorStrokePaint.setStrokeWidth(2.2f * density);
        cursorStrokePaint.setStrokeJoin(Paint.Join.ROUND);

        hintPillPaint.setColor(panelColor);
        hintPillPaint.setStyle(Paint.Style.FILL);

        hintBorderPaint.setColor(borderColor);
        hintBorderPaint.setStyle(Paint.Style.STROKE);
        hintBorderPaint.setStrokeWidth(1f * density);

        hintTextPaint.setColor(textColor);
        hintTextPaint.setTextSize(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 12.5f, context.getResources().getDisplayMetrics()));
        Typeface semiBold = ResourcesCompat.getFont(context, R.font.open_sans_semibold);
        if (semiBold != null) {
            hintTextPaint.setTypeface(semiBold);
        }
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        tooltipCard = findViewById(R.id.cardTourTooltip);
    }

    public void setInteractionListener(@Nullable InteractionListener listener) {
        this.listener = listener;
    }

    public void setSafeAreaInsets(int left, int top, int right, int bottom) {
        if (safeLeft == left && safeTop == top && safeRight == right && safeBottom == bottom) {
            return;
        }
        safeLeft = left;
        safeTop = top;
        safeRight = right;
        safeBottom = bottom;
        if (getVisibility() == View.VISIBLE) {
            positionTooltipCard();
            invalidate();
        }
    }

    public void prepareForShow() {
        if (tooltipCard != null) {
            tooltipCard.setAlpha(0f);
        }
    }

    public void clearSpotlight() {
        cancelAnimations();
        hasTarget = false;
        emptyZoneHint = null;
        showingNudge = false;
        nudgeProgress = 0f;
        if (tooltipCard != null) {
            tooltipCard.setAlpha(1f);
        }
        invalidate();
    }

    public void setSpotlightTarget(
            @Nullable RectF rawRectInOverlay,
            @Nullable String zoneHint,
            boolean animateTransition) {
        cancelAnimations();
        emptyZoneHint = zoneHint;

        if (rawRectInOverlay == null || rawRectInOverlay.width() <= 0f || rawRectInOverlay.height() <= 0f) {
            hasTarget = false;
            showingNudge = false;
            positionTooltipCard();
            if (tooltipCard != null && tooltipCard.getAlpha() < 1f) {
                tooltipCard.setAlpha(1f);
            }
            invalidate();
            return;
        }

        RectF padded = new RectF(
                Math.max(4f * density, rawRectInOverlay.left - spotPaddingPx),
                Math.max(4f * density, rawRectInOverlay.top - spotPaddingPx),
                Math.min(Math.max(getWidth(), 1) - 4f * density, rawRectInOverlay.right + spotPaddingPx),
                Math.min(Math.max(getHeight(), 1) - 4f * density, rawRectInOverlay.bottom + spotPaddingPx));

        boolean hadPrevious = hasTarget && currentSpotRect.width() > 0f && currentSpotRect.height() > 0f;
        hasTarget = true;
        targetSpotRect.set(padded);

        CursorAnchor nextCursor = computeCursorAnchor(
                padded.left, padded.top, padded.right, padded.bottom,
                getWidth(), getHeight(), safeLeft, safeTop, safeRight, safeBottom, density);
        targetCursorX = nextCursor.tipX;
        targetCursorY = nextCursor.tipY;
        cursorPointsRight = nextCursor.pointRight;

        boolean animationsAllowed = ValueAnimator.areAnimatorsEnabled();
        if (animateTransition && hadPrevious && animationsAllowed) {
            startSpotRect.set(currentSpotRect);
            startCursorX = currentCursorX;
            startCursorY = currentCursorY;

            glideAnimator = ValueAnimator.ofFloat(0f, 1f);
            glideAnimator.setDuration(GLIDE_DURATION_MS);
            glideAnimator.setInterpolator(new FastOutSlowInInterpolator());
            glideAnimator.addUpdateListener(anim -> {
                float t = (float) anim.getAnimatedValue();
                currentSpotRect.set(
                        lerp(startSpotRect.left, targetSpotRect.left, t),
                        lerp(startSpotRect.top, targetSpotRect.top, t),
                        lerp(startSpotRect.right, targetSpotRect.right, t),
                        lerp(startSpotRect.bottom, targetSpotRect.bottom, t));
                currentCursorX = lerp(startCursorX, targetCursorX, t);
                currentCursorY = lerp(startCursorY, targetCursorY, t);
                invalidate();
            });
            glideAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    currentSpotRect.set(targetSpotRect);
                    currentCursorX = targetCursorX;
                    currentCursorY = targetCursorY;
                    startFiniteTapNudge();
                }
            });
            glideAnimator.start();
        } else {
            currentSpotRect.set(targetSpotRect);
            currentCursorX = targetCursorX;
            currentCursorY = targetCursorY;
            if (animationsAllowed) {
                startFiniteTapNudge();
            } else {
                showingNudge = false;
                nudgeProgress = 0f;
            }
        }

        positionTooltipCard();
        if (tooltipCard != null && tooltipCard.getAlpha() < 1f) {
            tooltipCard.setAlpha(1f);
        }
        invalidate();
    }

    private void startFiniteTapNudge() {
        if (!ValueAnimator.areAnimatorsEnabled() || !hasTarget) {
            showingNudge = false;
            nudgeProgress = 0f;
            invalidate();
            return;
        }
        showingNudge = true;
        nudgeAnimator = ValueAnimator.ofFloat(0f, 1f);
        nudgeAnimator.setDuration(NUDGE_DURATION_MS);
        nudgeAnimator.setRepeatCount(1);
        nudgeAnimator.setInterpolator(new DecelerateInterpolator());
        nudgeAnimator.addUpdateListener(anim -> {
            nudgeProgress = (float) anim.getAnimatedValue();
            invalidate();
        });
        nudgeAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                showingNudge = false;
                nudgeProgress = 0f;
                invalidate();
            }
        });
        nudgeAnimator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int parentW = MeasureSpec.getSize(widthMeasureSpec);
        int parentH = MeasureSpec.getSize(heightMeasureSpec);
        if (tooltipCard != null && parentW > 0) {
            int safeW = Math.max(0, parentW - safeLeft - safeRight);
            int maxAvail = Math.max(0, safeW - (int) (2f * cardMarginPx));
            int desiredW = (int) Math.min(maxCardWidthPx, maxAvail);
            if (desiredW <= 0) {
                desiredW = Math.max(1, parentW - (int) (2f * cardMarginPx));
            }
            LayoutParams lp = (LayoutParams) tooltipCard.getLayoutParams();
            if (lp != null && lp.width != desiredW) {
                lp.width = desiredW;
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (tooltipCard != null && parentH > 0) {
            int maxH = Math.max(120, parentH - safeTop - safeBottom - (int) (2f * cardMarginPx));
            if (tooltipCard.getMeasuredHeight() > maxH) {
                int wSpec = MeasureSpec.makeMeasureSpec(tooltipCard.getMeasuredWidth(), MeasureSpec.EXACTLY);
                int hSpec = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
                tooltipCard.measure(wSpec, hSpec);
            }
        }
    }

    public void positionTooltipCard() {
        if (tooltipCard == null || getWidth() <= 0 || getHeight() <= 0) return;

        int safeW = Math.max(0, getWidth() - safeLeft - safeRight);
        int maxAvail = Math.max(1, safeW - (int) (2f * cardMarginPx));
        int desiredWidth = (int) Math.min(maxCardWidthPx, maxAvail);
        if (desiredWidth <= 0) {
            desiredWidth = maxAvail;
        }

        int cardW = tooltipCard.getMeasuredWidth();
        int cardH = tooltipCard.getMeasuredHeight();
        if (cardW != desiredWidth || cardH <= 0) {
            int widthSpec = MeasureSpec.makeMeasureSpec(desiredWidth, MeasureSpec.EXACTLY);
            int maxH = Math.max(120, getHeight() - safeTop - safeBottom - (int) (2f * cardMarginPx));
            int heightSpec = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
            tooltipCard.measure(widthSpec, heightSpec);
            cardW = tooltipCard.getMeasuredWidth();
            cardH = tooltipCard.getMeasuredHeight();
        }

        CardPlacement placement = computeCardPlacement(
                safeLeft,
                safeTop,
                getWidth() - safeRight,
                getHeight() - safeBottom,
                hasTarget,
                targetSpotRect.left,
                targetSpotRect.top,
                targetSpotRect.right,
                targetSpotRect.bottom,
                cardW,
                cardH,
                cardMarginPx,
                cardGapPx);

        tooltipCard.setTranslationX(placement.left);
        tooltipCard.setTranslationY(placement.top);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (getVisibility() == View.VISIBLE) {
            positionTooltipCard();
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);

        scrimPath.reset();
        scrimPath.setFillType(Path.FillType.EVEN_ODD);
        scrimPath.addRect(0f, 0f, getWidth(), getHeight(), Path.Direction.CW);
        if (hasTarget && currentSpotRect.width() > 0f && currentSpotRect.height() > 0f) {
            scrimPath.addRoundRect(currentSpotRect, spotRadiusPx, spotRadiusPx, Path.Direction.CW);
        }
        canvas.drawPath(scrimPath, scrimPaint);

        if (hasTarget && currentSpotRect.width() > 0f && currentSpotRect.height() > 0f) {
            ringRect.set(currentSpotRect);
            canvas.drawRoundRect(ringRect, spotRadiusPx, spotRadiusPx, ringPaint);
            ringRect.inset(-1.5f * density, -1.5f * density);
            canvas.drawRoundRect(ringRect, spotRadiusPx + 1.5f * density, spotRadiusPx + 1.5f * density, ringOuterPaint);

            if (emptyZoneHint != null && !emptyZoneHint.isEmpty()) {
                drawEmptyZoneHint(canvas, currentSpotRect, emptyZoneHint);
            }
        }
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        super.dispatchDraw(canvas);
        if (hasTarget && currentSpotRect.width() > 0f && currentSpotRect.height() > 0f) {
            drawAnimatedCursor(canvas);
        }
    }

    private void drawEmptyZoneHint(@NonNull Canvas canvas, @NonNull RectF rect, @NonNull String label) {
        float textWidth = hintTextPaint.measureText(label);
        float maxTextW = Math.max(40f * density, rect.width() - 28f * density);
        String display = label;
        if (textWidth > maxTextW) {
            int count = hintTextPaint.breakText(label, true, maxTextW, null);
            display = count > 3 ? label.substring(0, count - 1) + "…" : label;
            textWidth = hintTextPaint.measureText(display);
        }
        Paint.FontMetrics fm = hintTextPaint.getFontMetrics();
        float textH = fm.descent - fm.ascent;
        float padH = 12f * density;
        float padV = 6f * density;
        float pillW = textWidth + padH * 2f;
        float pillH = textH + padV * 2f;
        float cx = rect.centerX();
        float cy = rect.centerY();

        hintPillRect.set(cx - pillW / 2f, cy - pillH / 2f, cx + pillW / 2f, cy + pillH / 2f);
        canvas.drawRoundRect(hintPillRect, 8f * density, 8f * density, hintPillPaint);
        canvas.drawRoundRect(hintPillRect, 8f * density, 8f * density, hintBorderPaint);

        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(display, cx - textWidth / 2f, baseline, hintTextPaint);
    }

    private void drawAnimatedCursor(@NonNull Canvas canvas) {
        float dip = 0f;
        if (showingNudge) {
            float wave = (float) Math.sin(nudgeProgress * Math.PI);
            dip = 5f * density * wave;

            float rippleRadius = (6f + 16f * nudgeProgress) * density;
            int rippleAlpha = (int) (175f * (1f - nudgeProgress));
            tapRipplePaint.setAlpha(Math.max(0, rippleAlpha));
            canvas.drawCircle(currentCursorX, currentCursorY, rippleRadius, tapRipplePaint);
        }

        float dirSign = cursorPointsRight ? -1f : 1f;
        float tipX = currentCursorX + dirSign * (-dip * 0.55f);
        float tipY = currentCursorY + (-dip * 0.55f);

        // Bentuk kursor panah miring tegas agar mudah dikenali sebagai penunjuk fitur.
        float s = density;
        cursorPath.reset();
        if (!cursorPointsRight) {
            cursorPath.moveTo(tipX, tipY);
            cursorPath.lineTo(tipX + 2f * s, tipY + 23f * s);
            cursorPath.lineTo(tipX + 8.5f * s, tipY + 17.5f * s);
            cursorPath.lineTo(tipX + 13.5f * s, tipY + 26.5f * s);
            cursorPath.lineTo(tipX + 17.5f * s, tipY + 24.5f * s);
            cursorPath.lineTo(tipX + 12.5f * s, tipY + 15.5f * s);
            cursorPath.lineTo(tipX + 20f * s, tipY + 15f * s);
            cursorPath.close();
        } else {
            cursorPath.moveTo(tipX, tipY);
            cursorPath.lineTo(tipX - 2f * s, tipY + 23f * s);
            cursorPath.lineTo(tipX - 8.5f * s, tipY + 17.5f * s);
            cursorPath.lineTo(tipX - 13.5f * s, tipY + 26.5f * s);
            cursorPath.lineTo(tipX - 17.5f * s, tipY + 24.5f * s);
            cursorPath.lineTo(tipX - 12.5f * s, tipY + 15.5f * s);
            cursorPath.lineTo(tipX - 20f * s, tipY + 15f * s);
            cursorPath.close();
        }

        canvas.drawPath(cursorPath, cursorFillPaint);
        canvas.drawPath(cursorPath, cursorStrokePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            touchDownX = event.getX();
            touchDownY = event.getY();
            return true;
        }
        if (event.getAction() == MotionEvent.ACTION_UP) {
            float dx = event.getX() - touchDownX;
            float dy = event.getY() - touchDownY;
            float slop = 18f * density;
            if (dx * dx + dy * dy <= slop * slop && hasTarget && currentSpotRect.contains(event.getX(), event.getY())) {
                performClick();
                if (listener != null) {
                    listener.onTargetTapped();
                }
            }
            return true;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE && event.getAction() == KeyEvent.ACTION_UP) {
            if (listener != null) {
                listener.onEscapePressed();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    public void cancelAnimations() {
        if (glideAnimator != null) {
            glideAnimator.cancel();
            glideAnimator = null;
        }
        if (nudgeAnimator != null) {
            nudgeAnimator.cancel();
            nudgeAnimator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimations();
        super.onDetachedFromWindow();
    }

    @NonNull
    public static CursorAnchor computeCursorAnchor(
            float spotLeft,
            float spotTop,
            float spotRight,
            float spotBottom,
            float overlayW,
            float overlayH,
            float safeLeft,
            float safeTop,
            float safeRightInset,
            float safeBottomInset,
            float density) {
        float spotW = Math.max(0f, spotRight - spotLeft);
        float spotH = Math.max(0f, spotBottom - spotTop);
        float cursorW = 22f * density;
        float cursorH = 29f * density;
        float maxX = Math.max(safeLeft + cursorW, overlayW - safeRightInset - 6f * density);
        float maxY = Math.max(safeTop + cursorH, overlayH - safeBottomInset - cursorH - 6f * density);

        // Letakkan ujung kursor tepat di tepi sorotan dengan arah berlawanan dari tepi layar terdekat.
        boolean nearRightEdge = (spotRight + cursorW) > maxX;
        float tipX;
        boolean pointRight;
        if (nearRightEdge) {
            tipX = Math.max(safeLeft + cursorW, spotLeft + Math.min(spotW * 0.28f, 24f * density));
            pointRight = true;
        } else {
            tipX = Math.min(maxX - cursorW, spotRight - Math.min(spotW * 0.22f, 26f * density));
            pointRight = false;
        }

        float preferredTipY = spotTop + Math.min(spotH * 0.58f, 84f * density);
        float tipY = clamp(preferredTipY, safeTop + 8f * density, maxY);
        return new CursorAnchor(tipX, tipY, pointRight);
    }

    /**
     * Menghitung posisi kartu tooltip agar selalu berada di dalam safe area tanpa menutupi target sorotan.
     */
    @NonNull
    public static CardPlacement computeCardPlacement(
            float safeLeft,
            float safeTop,
            float safeRight,
            float safeBottom,
            boolean hasTarget,
            float spotLeft,
            float spotTop,
            float spotRight,
            float spotBottom,
            float cardW,
            float cardH,
            float marginPx,
            float gapPx) {
        float minLeft = safeLeft + marginPx;
        float maxLeft = Math.max(minLeft, safeRight - marginPx - cardW);
        float minTop = safeTop + marginPx;
        float maxTop = Math.max(minTop, safeBottom - marginPx - cardH);

        float spotW = spotRight - spotLeft;
        float spotH = spotBottom - spotTop;
        if (!hasTarget || spotW <= 0f || spotH <= 0f) {
            float centeredLeft = clamp((safeLeft + safeRight - cardW) * 0.5f, minLeft, maxLeft);
            float centeredTop = clamp((safeTop + safeBottom - cardH) * 0.5f, minTop, maxTop);
            return new CardPlacement(centeredLeft, centeredTop, PlacementSide.CENTER);
        }

        float spotCenterX = (spotLeft + spotRight) * 0.5f;
        float spotCenterY = (spotTop + spotBottom) * 0.5f;
        float centeredX = clamp(spotCenterX - cardW * 0.5f, minLeft, maxLeft);
        float centeredY = clamp(spotCenterY - cardH * 0.5f, minTop, maxTop);

        float belowTop = spotBottom + gapPx;
        if (belowTop + cardH <= safeBottom - marginPx) {
            return new CardPlacement(centeredX, belowTop, PlacementSide.BELOW);
        }

        float aboveTop = spotTop - gapPx - cardH;
        if (aboveTop >= minTop) {
            return new CardPlacement(centeredX, aboveTop, PlacementSide.ABOVE);
        }

        float leftX = spotLeft - gapPx - cardW;
        if (leftX >= minLeft) {
            return new CardPlacement(leftX, centeredY, PlacementSide.LEFT);
        }

        float rightX = spotRight + gapPx;
        if (rightX + cardW <= safeRight - marginPx) {
            return new CardPlacement(rightX, centeredY, PlacementSide.RIGHT);
        }

        float spaceAbove = spotTop - minTop;
        float spaceBelow = (safeBottom - marginPx) - spotBottom;
        if (spaceBelow >= spaceAbove) {
            return new CardPlacement(centeredX, clamp(belowTop, minTop, maxTop), PlacementSide.BELOW);
        }
        return new CardPlacement(centeredX, clamp(aboveTop, minTop, maxTop), PlacementSide.ABOVE);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
