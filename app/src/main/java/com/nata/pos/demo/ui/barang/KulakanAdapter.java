package com.nata.pos.demo.ui.barang;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.UnitConverter;
import com.nata.pos.demo.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Adapter RecyclerView untuk Daftar Kulakan Supplier (mencegah ANR/OOM saat toko memiliki ribuan produk).
 */
final class KulakanAdapter extends RecyclerView.Adapter<KulakanAdapter.VH> {
    interface OnSelectionChanged {
        void onChanged();
    }

    private final List<ProductEntity> visibleItems = new ArrayList<>();
    private final Map<String, Boolean> checkedMap;
    private final Map<String, Integer> qtyMap;
    private final OnSelectionChanged listener;

    KulakanAdapter(
            @NonNull Map<String, Boolean> checkedMap,
            @NonNull Map<String, Integer> qtyMap,
            @NonNull OnSelectionChanged listener) {
        this.checkedMap = checkedMap;
        this.qtyMap = qtyMap;
        this.listener = listener;
    }

    void submitList(@NonNull List<ProductEntity> items) {
        visibleItems.clear();
        visibleItems.addAll(items);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context ctx = parent.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;

        MaterialCardView card = new MaterialCardView(ctx);
        RecyclerView.LayoutParams clp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = (int) (8 * d);
        card.setLayoutParams(clp);
        card.setRadius(12f * d);
        card.setCardElevation(0f);
        card.setCardBackgroundColor(ctx.getColor(R.color.dokan_panel));
        card.setStrokeWidth((int) d);
        card.setStrokeColor(ctx.getColor(R.color.dokan_border));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = (int) (10 * d);
        row.setPadding(pad, pad, pad, pad);

        CheckBox cb = new CheckBox(ctx);
        cb.setMinimumWidth((int) (44 * d));
        cb.setMinimumHeight((int) (44 * d));

        LinearLayout meta = new LinearLayout(ctx);
        meta.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        metaLp.setMarginEnd((int) (8 * d));
        meta.setLayoutParams(metaLp);

        TextView tvName = new TextView(ctx);
        tvName.setMaxLines(2);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvName.setTextColor(ctx.getColor(R.color.dokan_text));
        tvName.setTypeface(null, Typeface.BOLD);
        tvName.setTextSize(14f);

        TextView tvSub = new TextView(ctx);
        tvSub.setMaxLines(2);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        tvSub.setFontFeatureSettings("tnum");
        tvSub.setTextColor(ctx.getColor(R.color.dokan_muted));
        tvSub.setTextSize(12f);

        meta.addView(tvName);
        meta.addView(tvSub);

        int stepSize = (int) (44 * d);
        MaterialButton btnMinus = createStepperButton(ctx, "−", stepSize, d);
        TextView tvQty = new TextView(ctx);
        tvQty.setGravity(Gravity.CENTER);
        tvQty.setMinWidth((int) (34 * d));
        tvQty.setFontFeatureSettings("tnum");
        tvQty.setTypeface(null, Typeface.BOLD);
        tvQty.setTextColor(ctx.getColor(R.color.dokan_primary));
        MaterialButton btnPlus = createStepperButton(ctx, "+", stepSize, d);

        row.addView(cb);
        row.addView(meta);
        row.addView(btnMinus);
        row.addView(tvQty);
        row.addView(btnPlus);
        card.addView(row);

        return new VH(card, cb, tvName, tvSub, btnMinus, tvQty, btnPlus);
    }

    @NonNull
    private static MaterialButton createStepperButton(
            @NonNull Context ctx, @NonNull String label, int sizePx, float density) {
        MaterialButton btn = new MaterialButton(ctx, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btn.setText(label);
        btn.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        btn.setInsetTop(0);
        btn.setInsetBottom(0);
        btn.setMinimumWidth(sizePx);
        btn.setMinWidth(sizePx);
        btn.setMinimumHeight(sizePx);
        btn.setMinHeight(sizePx);
        btn.setPadding(0, 0, 0, 0);
        btn.setCornerRadius((int) (10 * density));
        btn.setTextColor(ctx.getColor(R.color.dokan_text));
        btn.setStrokeColor(ColorStateList.valueOf(ctx.getColor(R.color.dokan_border)));
        return btn;
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        ProductEntity p = visibleItems.get(position);
        String productId = p.productId;

        holder.tvName.setText(p.name);
        if (UnitConverter.isBulkQuarterBaseUnit(p.baseUnit)) {
            holder.tvSub.setText("Stok " + UnitConverter.formatQuarterKgWeight(p.stockQty)
                    + " · Modal " + CurrencyFormatter.formatRupiah(p.costPrice) + "/1/4 kg");
        } else {
            holder.tvSub.setText("Stok " + p.stockQty + " " + p.baseUnit
                    + " · Modal " + CurrencyFormatter.formatRupiah(p.costPrice));
        }
        holder.tvQty.setText(String.valueOf(qtyMap.getOrDefault(productId, 5)));
        holder.btnMinus.setContentDescription("Kurangi jumlah kulakan " + p.name);
        holder.btnPlus.setContentDescription("Tambah jumlah kulakan " + p.name);

        holder.cb.setOnCheckedChangeListener(null);
        holder.cb.setChecked(Boolean.TRUE.equals(checkedMap.get(productId)));
        holder.cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
            checkedMap.put(productId, isChecked);
            listener.onChanged();
        });

        holder.btnMinus.setOnClickListener(b -> {
            int next = Math.max(1, qtyMap.getOrDefault(productId, 1) - 1);
            qtyMap.put(productId, next);
            holder.tvQty.setText(String.valueOf(next));
            listener.onChanged();
        });

        holder.btnPlus.setOnClickListener(b -> {
            int next = qtyMap.getOrDefault(productId, 1) + 1;
            qtyMap.put(productId, next);
            checkedMap.put(productId, true);
            holder.cb.setChecked(true);
            holder.tvQty.setText(String.valueOf(next));
            listener.onChanged();
        });
    }

    @Override
    public int getItemCount() {
        return visibleItems.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final CheckBox cb;
        final TextView tvName;
        final TextView tvSub;
        final MaterialButton btnMinus;
        final TextView tvQty;
        final MaterialButton btnPlus;

        VH(
                @NonNull MaterialCardView card,
                @NonNull CheckBox cb,
                @NonNull TextView tvName,
                @NonNull TextView tvSub,
                @NonNull MaterialButton btnMinus,
                @NonNull TextView tvQty,
                @NonNull MaterialButton btnPlus) {
            super(card);
            this.cb = cb;
            this.tvName = tvName;
            this.tvSub = tvSub;
            this.btnMinus = btnMinus;
            this.tvQty = tvQty;
            this.btnPlus = btnPlus;
        }
    }
}
