package com.nata.pos.demo.ui.common;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.demo.R;

/**
 * Custom View tepi kertas struk thermal bergerigi (perforated zig-zag receipt edge)
 * untuk dialog Pembayaran Berhasil (#09) dan Live Preview Template Struk (#24–#25).
 */
public class ZigZagEdgeView extends View {
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path fillPath = new Path();
    private final Path strokePath = new Path();
    private boolean invertBottom = false;

    public ZigZagEdgeView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public ZigZagEdgeView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
        if (attrs != null) {
            String tag = attrs.getAttributeValue("http://schemas.android.com/apk/res/android", "tag");
            invertBottom = "bottom".equalsIgnoreCase(tag);
        }
    }

    public ZigZagEdgeView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(context.getColor(R.color.dokan_panel));

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(context.getResources().getDisplayMetrics().density);
        borderPaint.setColor(context.getColor(R.color.dokan_border));
    }

    public void setInvertBottom(boolean invertBottom) {
        this.invertBottom = invertBottom;
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float toothWidth = 10f * getResources().getDisplayMetrics().density;
        int count = Math.max(8, (int) Math.floor(w / toothWidth));
        float step = (float) w / count;

        fillPath.reset();
        strokePath.reset();
        if (!invertBottom) {
            // Tepi atas struk: gigi menghadap ke atas, dasar rapat menyatu ke kertas tanpa garis sambungan
            fillPath.moveTo(0f, h);
            strokePath.moveTo(0f, h);
            for (int i = 0; i < count; i++) {
                float x0 = i * step;
                float peakX = x0 + step * 0.5f;
                float endX = x0 + step;
                fillPath.lineTo(peakX, 1f);
                fillPath.lineTo(endX, h);
                strokePath.lineTo(peakX, 1f);
                strokePath.lineTo(endX, h);
            }
            fillPath.lineTo(w, h);
            fillPath.close();
        } else {
            // Tepi bawah struk: dasar rapat di atas menyatu ke kertas, gigi menghadap ke bawah
            fillPath.moveTo(0f, 0f);
            fillPath.lineTo(w, 0f);
            strokePath.moveTo(w, 0f);
            for (int i = count - 1; i >= 0; i--) {
                float x0 = i * step;
                float peakX = x0 + step * 0.5f;
                fillPath.lineTo(peakX, h - 1f);
                fillPath.lineTo(x0, 0f);
                strokePath.lineTo(peakX, h - 1f);
                strokePath.lineTo(x0, 0f);
            }
            fillPath.close();
        }
        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(strokePath, borderPaint);
    }
}
