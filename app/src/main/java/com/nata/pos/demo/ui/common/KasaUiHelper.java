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

/**
 * Helper gaya komponen UI dinamis Dokan (Chip filter pill & palet pastel produk/pelanggan).
 */
public final class KasaUiHelper {
    private static final int[][] PASTEL_PAIRS = {
        {R.color.dokan_pastel_amber_bg, R.color.dokan_pastel_amber_fg},
        {R.color.dokan_pastel_mint_bg, R.color.dokan_pastel_mint_fg},
        {R.color.dokan_pastel_peach_bg, R.color.dokan_pastel_peach_fg},
        {R.color.dokan_pastel_teal_bg, R.color.dokan_pastel_teal_fg},
        {R.color.dokan_pastel_sky_bg, R.color.dokan_pastel_sky_fg},
        {R.color.dokan_pastel_lavender_bg, R.color.dokan_pastel_lavender_fg},
        {R.color.dokan_pastel_olive_bg, R.color.dokan_pastel_olive_fg},
        {R.color.dokan_pastel_slate_bg, R.color.dokan_pastel_slate_fg}
    };

    private KasaUiHelper() {}

    @NonNull
    public static int[] resolvePastelPair(@NonNull Context context, @NonNull String seed) {
        int idx = Math.abs(seed.hashCode()) % PASTEL_PAIRS.length;
        return new int[]{
            context.getColor(PASTEL_PAIRS[idx][0]),
            context.getColor(PASTEL_PAIRS[idx][1])
        };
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
                ShapeAppearanceModel.builder().setAllCornerSizes(999f * density).build());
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
