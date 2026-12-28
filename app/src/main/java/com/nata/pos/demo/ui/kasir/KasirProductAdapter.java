package com.nata.pos.demo.ui.kasir;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.domain.CartItem;
import com.nata.pos.core.domain.CartState;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.MainActivity;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.KasaUiHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapter daftar produk Kasir Dokan:
 * - Thumbnail inisial pastel kotak bulat 42dp
 * - Produk 1 satuan: + Tambah yang berubah menjadi stepper inline − qty +
 * - Produk multi-satuan: strip tombol satuan langsung inline di baris produk
 */
public class KasirProductAdapter extends RecyclerView.Adapter<KasirProductAdapter.VH> {
    public interface Listener {
        void onUnitAddClicked(@NonNull ProductWithUnits product, @NonNull ProductUnitEntity unit);
        void onInlineDelta(@NonNull ProductWithUnits product, @NonNull CartItem cartItem, int nextQty);
    }

    private final List<ProductWithUnits> items = new ArrayList<>();
    private final Listener listener;
    private CartState cartState = new CartState();

    public KasirProductAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void submitList(@NonNull List<ProductWithUnits> next) {
        items.clear();
        items.addAll(next);
        notifyDataSetChanged();
    }

    public void updateCartState(@NonNull CartState nextCart) {
        this.cartState = nextCart;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_kasir_product, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        ProductWithUnits item = items.get(position);
        Context ctx = holder.itemView.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;

        if (holder.tvThumb != null) {
            int[] pastel = KasaUiHelper.resolvePastelPair(ctx, item.product.name);
            GradientDrawable thumbBg = new GradientDrawable();
            thumbBg.setShape(GradientDrawable.RECTANGLE);
            thumbBg.setCornerRadius(10f * d);
            thumbBg.setColor(pastel[0]);
            holder.tvThumb.setBackground(thumbBg);
            holder.tvThumb.setTextColor(pastel[1]);
            holder.tvThumb.setText(MainActivity.extractInitials(item.product.name));
        }

        holder.tvName.setText(item.product.name);
        holder.tvPrice.setText(CurrencyFormatter.formatRupiah(item.product.sellPrice)
                + "/" + item.product.baseUnit);

        int stock = item.product.stockQty;
        if (stock <= 0) {
            holder.tvStockBadge.setText("Habis");
            holder.tvStockBadge.setBackgroundResource(R.drawable.bg_badge_danger);
            holder.tvStockBadge.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
        } else if (stock <= item.product.minStock) {
            holder.tvStockBadge.setText("Sisa " + stock + " " + item.product.baseUnit);
            holder.tvStockBadge.setBackgroundResource(R.drawable.bg_badge_warning);
            holder.tvStockBadge.setTextColor(ctx.getColor(R.color.dokan_warning));
        } else {
            holder.tvStockBadge.setText("Stok " + stock + " " + item.product.baseUnit);
            holder.tvStockBadge.setBackgroundResource(R.drawable.bg_dokan_input);
            holder.tvStockBadge.setTextColor(ctx.getColor(R.color.dokan_muted_on_soft));
        }

        boolean isMultiUnit = item.units.size() > 1;
        CartItem baseCartItem = findBaseCartItem(item);

        if (stock <= 0) {
            holder.panelStepper.setVisibility(View.GONE);
            holder.tvUnitBadge.setVisibility(View.GONE);
            holder.scrollInlineUnits.setVisibility(View.GONE);
            holder.btnAdd.setVisibility(View.VISIBLE);
            holder.btnAdd.setEnabled(false);
            holder.btnAdd.setText("Habis");
            holder.rowMain.setOnClickListener(null);
            holder.btnAdd.setOnClickListener(null);
        } else if (isMultiUnit) {
            holder.btnAdd.setVisibility(View.GONE);
            holder.panelStepper.setVisibility(View.GONE);
            holder.tvUnitBadge.setVisibility(View.VISIBLE);
            int totalInCart = cartState.totalQtyForProduct(item.product.productId);
            if (totalInCart > 0) {
                holder.tvUnitBadge.setText(totalInCart + " di keranjang");
                holder.tvUnitBadge.setBackgroundResource(R.drawable.bg_badge_primary_soft);
                holder.tvUnitBadge.setTextColor(ctx.getColor(R.color.dokan_primary));
            } else {
                holder.tvUnitBadge.setText("Multi-satuan");
                holder.tvUnitBadge.setBackgroundResource(R.drawable.bg_dokan_input);
                holder.tvUnitBadge.setTextColor(ctx.getColor(R.color.dokan_muted_on_soft));
            }

            holder.scrollInlineUnits.setVisibility(View.VISIBLE);
            int usedBase = computeUsedBaseStock(item.product.productId);
            int availBase = Math.max(0, stock - usedBase);
            int unitCount = item.units.size();
            boolean reuseButtons = holder.containerInlineUnits.getChildCount() == unitCount;
            if (!reuseButtons) {
                holder.containerInlineUnits.removeAllViews();
            }

            for (int i = 0; i < unitCount; i++) {
                ProductUnitEntity u = item.units.get(i);
                CartItem ci = cartState.findByKey(item.product.productId + "::" + u.unitId);
                boolean canAdd = availBase >= u.conversionQty;

                MaterialButton pill;
                if (reuseButtons && holder.containerInlineUnits.getChildAt(i) instanceof MaterialButton) {
                    pill = (MaterialButton) holder.containerInlineUnits.getChildAt(i);
                } else {
                    pill = new MaterialButton(ctx, null,
                            com.google.android.material.R.attr.materialButtonOutlinedStyle);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, (int) (44 * d));
                    if (i > 0) lp.setMarginStart((int) (8 * d));
                    pill.setLayoutParams(lp);
                    pill.setInsetTop(0);
                    pill.setInsetBottom(0);
                    pill.setMinimumHeight((int) (44 * d));
                    pill.setMinHeight((int) (44 * d));
                    pill.setPadding((int) (12 * d), 0, (int) (12 * d), 0);
                    pill.setCornerRadius((int) (10 * d));
                    pill.setAllCaps(false);
                    pill.setTextSize(12f);
                    pill.setFontFeatureSettings("tnum");
                    pill.setStrokeWidth((int) d);
                    holder.containerInlineUnits.addView(pill);
                }

                String conv = u.conversionQty > 1 ? " (" + u.conversionQty + ")" : "";
                String qtyTag = ci != null ? " [" + ci.qty + "]" : "";
                pill.setText("+ " + u.unitName + conv + " · " + CurrencyFormatter.formatRupiah(u.unitPrice) + qtyTag);

                boolean activeInCart = ci != null;
                pill.setBackgroundTintList(ColorStateList.valueOf(ctx.getColor(
                        activeInCart ? R.color.dokan_primary_soft : R.color.dokan_panel_soft)));
                pill.setStrokeColor(ColorStateList.valueOf(ctx.getColor(
                        activeInCart ? R.color.dokan_primary : R.color.dokan_border)));
                pill.setTextColor(ctx.getColor(
                        activeInCart ? R.color.dokan_primary : R.color.dokan_text));
                pill.setEnabled(canAdd);
                pill.setOnClickListener(v -> listener.onUnitAddClicked(item, u));
            }

            ProductUnitEntity base = item.getBaseUnitEntry();
            holder.rowMain.setOnClickListener(v -> {
                if (base != null) listener.onUnitAddClicked(item, base);
            });
        } else {
            holder.scrollInlineUnits.setVisibility(View.GONE);
            holder.tvUnitBadge.setVisibility(View.GONE);
            ProductUnitEntity singleUnit = item.units.isEmpty() ? null : item.units.get(0);
            if (baseCartItem != null) {
                holder.btnAdd.setVisibility(View.GONE);
                holder.panelStepper.setVisibility(View.VISIBLE);
                holder.tvTileQty.setText(String.valueOf(baseCartItem.qty));
                final String cartKey = baseCartItem.getKey();
                holder.btnTileMinus.setOnClickListener(v -> {
                    CartItem live = cartState.findByKey(cartKey);
                    if (live != null) listener.onInlineDelta(item, live, live.qty - 1);
                });
                holder.btnTilePlus.setOnClickListener(v -> {
                    CartItem live = cartState.findByKey(cartKey);
                    if (live != null) listener.onInlineDelta(item, live, live.qty + 1);
                });
            } else {
                holder.panelStepper.setVisibility(View.GONE);
                holder.btnAdd.setVisibility(View.VISIBLE);
                holder.btnAdd.setEnabled(singleUnit != null);
                holder.btnAdd.setText("+ Tambah");
            }
            View.OnClickListener addAction = v -> {
                if (singleUnit != null) listener.onUnitAddClicked(item, singleUnit);
            };
            holder.rowMain.setOnClickListener(addAction);
            holder.btnAdd.setOnClickListener(addAction);
        }
    }

    private int computeUsedBaseStock(@NonNull String productId) {
        int used = 0;
        for (CartItem ci : cartState.items) {
            if (ci.product.productId.equals(productId)) {
                used += ci.qty * ci.unit.conversionQty;
            }
        }
        return used;
    }

    private CartItem findBaseCartItem(@NonNull ProductWithUnits item) {
        ProductUnitEntity base = item.getBaseUnitEntry();
        if (base == null) return null;
        return cartState.findByKey(item.product.productId + "::" + base.unitId);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final View rowMain;
        @Nullable final View viewCategoryStrip;
        @Nullable final TextView tvThumb;
        final TextView tvName;
        final TextView tvUnitBadge;
        final TextView tvPrice;
        final TextView tvStockBadge;
        final MaterialButton btnAdd;
        final View panelStepper;
        final MaterialButton btnTileMinus;
        final TextView tvTileQty;
        final MaterialButton btnTilePlus;
        final View scrollInlineUnits;
        final LinearLayout containerInlineUnits;

        VH(@NonNull View itemView) {
            super(itemView);
            rowMain = itemView.findViewById(R.id.rowProductMain);
            viewCategoryStrip = itemView.findViewById(R.id.viewCategoryStrip);
            tvThumb = itemView.findViewById(R.id.tvProdThumb);
            tvName = itemView.findViewById(R.id.tvProdName);
            tvUnitBadge = itemView.findViewById(R.id.tvProdUnitBadge);
            tvPrice = itemView.findViewById(R.id.tvProdPrice);
            tvStockBadge = itemView.findViewById(R.id.tvProdStockBadge);
            btnAdd = itemView.findViewById(R.id.btnAddProduct);
            panelStepper = itemView.findViewById(R.id.panelInlineStepper);
            btnTileMinus = itemView.findViewById(R.id.btnTileMinus);
            tvTileQty = itemView.findViewById(R.id.tvTileQty);
            btnTilePlus = itemView.findViewById(R.id.btnTilePlus);
            scrollInlineUnits = itemView.findViewById(R.id.scrollInlineUnits);
            containerInlineUnits = itemView.findViewById(R.id.containerInlineUnits);
        }
    }
}
