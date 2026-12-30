package com.nata.pos.demo.ui.common;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.google.android.material.chip.Chip;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.nata.pos.demo.R;

public final class KasaUiHelper {
    private KasaUiHelper() {}

    @NonNull
    public static int[] resolvePastelPair(@NonNull Context context, @NonNull String seed) {
        return new int[]{context.getColor(R.color.dokan_panel_soft), context.getColor(R.color.dokan_muted_on_soft)};
    }

    @NonNull
    public static Chip createFilterChip(@NonNull Context context, @NonNull String label, boolean checked) {
        float density = context.getResources().getDisplayMetrics().density;
        Chip chip = new Chip(context);
        chip.setId(View.generateViewId());
        chip.setText(label);
        chip.setCheckable(true);
        chip.setChecked(checked);
        chip.setCheckedIconVisible(false);
        chip.setEnsureMinTouchTargetSize(true);
        chip.setChipMinHeight(38f * density);
        chip.setShapeAppearanceModel(
                ShapeAppearanceModel.builder().setAllCornerSizes(10f * density).build());
        chip.setChipStrokeWidth(density);
        chip.setTextSize(13f);
        chip.setTypeface(ResourcesCompat.getFont(context, R.font.open_sans_semibold));
        ColorStateList bg = ContextCompat.getColorStateList(context, R.color.selector_chip_kasa_bg);
        ColorStateList text = ContextCompat.getColorStateList(context, R.color.selector_chip_kasa_text);
        ColorStateList stroke = ContextCompat.getColorStateList(context, R.color.selector_chip_kasa_stroke);
        if (bg != null) chip.setChipBackgroundColor(bg);
        if (text != null) chip.setTextColor(text);
        if (stroke != null) chip.setChipStrokeColor(stroke);
        return chip;
    }
}
