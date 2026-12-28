package com.nata.pos.demo.ui.common;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.core.service.ProfitLossReportService;
import com.nata.pos.demo.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Grafik batang 4 minggu berwarna Forest Green (#124E36) pada layar Laporan Laba/Rugi (#26).
 */
public class WeeklyBarChartView extends View {
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint negBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private final List<ProfitLossReportService.WeeklyProfitBucket> buckets = new ArrayList<>();

    public WeeklyBarChartView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public WeeklyBarChartView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public WeeklyBarChartView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        float density = dm.density;

        barPaint.setColor(context.getColor(R.color.dokan_primary));
        negBarPaint.setColor(context.getColor(R.color.dokan_danger));
        trackPaint.setColor(context.getColor(R.color.dokan_panel_soft));

        labelPaint.setColor(context.getColor(R.color.dokan_muted));
        labelPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, dm));
        labelPaint.setTextAlign(Paint.Align.CENTER);

        valuePaint.setColor(context.getColor(R.color.dokan_text));
        valuePaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, dm));
        valuePaint.setFakeBoldText(true);
        valuePaint.setTextAlign(Paint.Align.CENTER);

        setMinimumHeight((int) (150 * density));
    }

    public void setBuckets(@NonNull List<ProfitLossReportService.WeeklyProfitBucket> next) {
        buckets.clear();
        buckets.addAll(next);
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (buckets.isEmpty()) return;

        float density = getResources().getDisplayMetrics().density;
        int w = getWidth();
        int h = getHeight();
        Paint.FontMetrics valFm = valuePaint.getFontMetrics();
        Paint.FontMetrics lblFm = labelPaint.getFontMetrics();
        float valTextHeight = Math.max(14f * density, valFm.descent - valFm.ascent);
        float lblTextHeight = Math.max(16f * density, lblFm.descent - lblFm.ascent);
        float topPad = valTextHeight + 10f * density;
        float bottomPad = lblTextHeight + 12f * density;
        float chartHeight = Math.max(24f * density, h - topPad - bottomPad);

        long maxAbs = 0L;
        for (ProfitLossReportService.WeeklyProfitBucket b : buckets) {
            maxAbs = Math.max(maxAbs, Math.abs(b.profit));
        }

        if (maxAbs == 0L) {
            canvas.drawText("Belum ada laba tercatat pada periode ini", w * 0.5f, h * 0.48f, labelPaint);
            return;
        }

        int n = buckets.size();
        float slot = (float) w / n;
        float barWidth = Math.min(38f * density, slot * 0.48f);
        float radius = 8f * density;
        float minValBaseline = -valFm.ascent + 2f * density;

        for (int i = 0; i < n; i++) {
            ProfitLossReportService.WeeklyProfitBucket b = buckets.get(i);
            float cx = slot * i + slot * 0.5f;
            float left = cx - barWidth * 0.5f;
            float right = cx + barWidth * 0.5f;

            // Track latar lembut
            rect.set(left, topPad, right, topPad + chartHeight);
            canvas.drawRoundRect(rect, radius, radius, trackPaint);

            float ratio = (float) Math.abs(b.profit) / (float) maxAbs;
            float barH = b.profit == 0L ? (4f * density) : Math.max(8f * density, chartHeight * ratio);
            float top = topPad + chartHeight - barH;

            rect.set(left, top, right, topPad + chartHeight);
            canvas.drawRoundRect(rect, radius, radius, b.profit < 0L ? negBarPaint : barPaint);

            String shortVal = formatCompactRp(b.profit);
            canvas.drawText(shortVal, cx, Math.max(minValBaseline, top - 6f * density), valuePaint);
            canvas.drawText(b.label, cx, h - lblFm.descent - 4f * density, labelPaint);
        }
    }

    @NonNull
    private static String formatCompactRp(long val) {
        long abs = Math.abs(val);
        String sign = val < 0 ? "-" : "";
        if (abs >= 1_000_000L) {
            return sign + String.format(java.util.Locale.ROOT, "%.1fjt", abs / 1_000_000.0);
        }
        if (abs >= 1_000L) {
            return sign + (abs / 1_000L) + "rb";
        }
        return sign + abs;
    }
}
