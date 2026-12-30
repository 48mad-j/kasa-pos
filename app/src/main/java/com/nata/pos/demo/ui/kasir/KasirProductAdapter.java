package com.nata.pos.demo.ui.kasir;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.domain.CartItem;
import com.nata.pos.core.domain.CartState;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.StoreMediaHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Adapter katalog Kasir terpadu KASA POS untuk tampilan Daftar (acuan 01, 05, 07)
 * dan Grid foto multi-satuan (acuan 02, 03, 06, 09, 10).
 * Foto dan satuan adalah atribut independen dalam satu katalog.
 */
public class KasirProductAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int VIEW_TYPE_LIST = 0;
    private static final int VIEW_TYPE_GRID = 1;

    public interface Listener {
        void onUnitAddClicked(@NonNull ProductWithUnits product, @NonNull ProductUnitEntity unit);
        void onInlineDelta(@NonNull ProductWithUnits product, @NonNull CartItem cartItem, int nextQty);
        void onMoreUnitsClicked(@NonNull ProductWithUnits product);
    }

    private final List<ProductWithUnits> items = new ArrayList<>();
    private final Listener listener;
    private CartState cartState = new CartState();
    private boolean gridMode = false;
    private boolean compactGridColumns = false;

    public KasirProductAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void setGridMode(boolean gridMode) {
        if (this.gridMode != gridMode) {
            this.gridMode = gridMode;
            notifyDataSetChanged();
        }
    }

    public boolean isGridMode() {
        return gridMode;
    }

    /** Aktifkan penumpukan vertikal tombol satuan saat kartu Grid sempit atau font besar. */
    public void setCompactGridColumns(boolean compact) {
        if (this.compactGridColumns != compact) {
            this.compactGridColumns = compact;
            if (gridMode) notifyDataSetChanged();
        }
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

    @Override
    public int getItemViewType(int position) {
        return gridMode ? VIEW_TYPE_GRID : VIEW_TYPE_LIST;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_GRID) {
            return new GridVH(inflater.inflate(R.layout.item_kasir_product_grid, parent, false));
        }
        return new ListVH(inflater.inflate(R.layout.item_kasir_product, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ProductWithUnits item = items.get(position);
        if (holder instanceof GridVH) {
            bindGrid((GridVH) holder, item);
        } else if (holder instanceof ListVH) {
            bindList((ListVH) holder, item);
        }
    }

    private void bindList(@NonNull ListVH holder, @NonNull ProductWithUnits item) {
        Context ctx = holder.itemView.getContext();
        holder.tvName.setText(item.product.name);

        // Foto produk opsional di Daftar (sembunyi rapi bila kosong/hilang)
        if (item.product.photoPath != null && !item.product.photoPath.trim().isEmpty()) {
            holder.ivPhoto.setVisibility(View.VISIBLE);
            StoreMediaHelper.bindProductPhotoAsync(holder.ivPhoto, item.product.photoPath, 160, loaded -> {
                if (!loaded) holder.ivPhoto.setVisibility(View.GONE);
            });
        } else {
            holder.ivPhoto.setTag(null);
            holder.ivPhoto.setImageDrawable(null);
            holder.ivPhoto.setVisibility(View.GONE);
        }

        int stock = item.product.stockQty;
        bindStockLabel(ctx, holder.tvStockBadge, item);

        boolean isMultiUnit = item.units.size() > 1;
        CartItem baseCartItem = findBaseCartItem(item);

        if (stock <= 0) {
            holder.panelMultiUnits.setVisibility(View.GONE);
            holder.tvPrice.setVisibility(View.VISIBLE);
            holder.tvPrice.setText(CurrencyFormatter.formatRupiah(item.product.sellPrice));
            holder.tvPrice.setAlpha(0.55f);
            holder.panelSingleAction.setVisibility(View.VISIBLE);
            holder.panelStepper.setVisibility(View.GONE);
            holder.btnAdd.setVisibility(View.VISIBLE);
            holder.btnAdd.setEnabled(false);
            holder.btnAdd.setAlpha(0.4f);
            holder.rowMain.setOnClickListener(null);
            holder.btnAdd.setOnClickListener(null);
        } else if (isMultiUnit) {
            holder.tvPrice.setVisibility(View.GONE);
            holder.panelSingleAction.setVisibility(View.GONE);
            holder.panelMultiUnits.setVisibility(View.VISIBLE);
            bindMultiUnitButtons(ctx, holder.containerInlineUnits, holder.btnMoreUnits, item, false);
            ProductUnitEntity base = item.getBaseUnitEntry();
            holder.rowMain.setOnClickListener(v -> {
                if (base != null) listener.onUnitAddClicked(item, base);
            });
        } else {
            holder.panelMultiUnits.setVisibility(View.GONE);
            holder.tvPrice.setVisibility(View.VISIBLE);
            holder.tvPrice.setAlpha(1f);
            holder.tvPrice.setText(CurrencyFormatter.formatRupiah(item.product.sellPrice));
            holder.panelSingleAction.setVisibility(View.VISIBLE);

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
                holder.btnAdd.setAlpha(singleUnit != null ? 1f : 0.4f);
            }
            View.OnClickListener addAction = v -> {
                if (singleUnit != null) listener.onUnitAddClicked(item, singleUnit);
            };
            holder.rowMain.setOnClickListener(addAction);
            holder.btnAdd.setOnClickListener(addAction);
        }
    }

    private void bindGrid(@NonNull GridVH holder, @NonNull ProductWithUnits item) {
        Context ctx = holder.itemView.getContext();
        holder.tvName.setText(item.product.name);
        bindStockLabel(ctx, holder.tvStock, item);

        // Area visual seragam: foto lokal ATAU fallback kemasan/satuan tanpa ikon gambar rusak
        String sizeCue = StoreMediaHelper.extractPackageSizeCue(item.product.name);
        holder.tvSizeCue.setText(sizeCue != null ? sizeCue : item.product.baseUnit);
        holder.tvNoPhotoStock.setText(item.product.stockQty <= 0
                ? "Stok habis"
                : ("Stok " + item.product.stockQty + " " + item.product.baseUnit.toLowerCase(Locale.ROOT)));

        if (item.product.photoPath != null && !item.product.photoPath.trim().isEmpty()) {
            holder.ivPhoto.setVisibility(View.VISIBLE);
            holder.panelNoPhoto.setVisibility(View.GONE);
            StoreMediaHelper.bindProductPhotoAsync(holder.ivPhoto, item.product.photoPath, 360, loaded -> {
                holder.ivPhoto.setVisibility(loaded ? View.VISIBLE : View.GONE);
                holder.panelNoPhoto.setVisibility(loaded ? View.GONE : View.VISIBLE);
            });
        } else {
            holder.ivPhoto.setTag(null);
            holder.ivPhoto.setImageDrawable(null);
            holder.ivPhoto.setVisibility(View.GONE);
            holder.panelNoPhoto.setVisibility(View.VISIBLE);
        }

        int stock = item.product.stockQty;
        boolean isMultiUnit = item.units.size() > 1;
        CartItem baseCartItem = findBaseCartItem(item);

        if (stock <= 0) {
            holder.panelMultiUnits.setVisibility(View.GONE);
            holder.panelSingleUnit.setVisibility(View.VISIBLE);
            holder.tvPrice.setText(CurrencyFormatter.formatRupiah(item.product.sellPrice));
            holder.tvPrice.setAlpha(0.55f);
            holder.panelStepper.setVisibility(View.GONE);
            holder.btnAdd.setVisibility(View.VISIBLE);
            holder.btnAdd.setEnabled(false);
            holder.btnAdd.setAlpha(0.4f);
            holder.cardRoot.setOnClickListener(null);
            holder.btnAdd.setOnClickListener(null);
        } else if (isMultiUnit) {
            holder.panelSingleUnit.setVisibility(View.GONE);
            holder.panelMultiUnits.setVisibility(View.VISIBLE);
            bindMultiUnitButtons(ctx, holder.containerUnits, holder.btnMoreUnits, item, true);
            ProductUnitEntity base = item.getBaseUnitEntry();
            holder.cardRoot.setOnClickListener(v -> {
                if (base != null) listener.onUnitAddClicked(item, base);
            });
        } else {
            holder.panelMultiUnits.setVisibility(View.GONE);
            holder.panelSingleUnit.setVisibility(View.VISIBLE);
            holder.tvPrice.setAlpha(1f);
            holder.tvPrice.setText(CurrencyFormatter.formatRupiah(item.product.sellPrice));

            ProductUnitEntity singleUnit = item.units.isEmpty() ? null : item.units.get(0);
            if (baseCartItem != null) {
                holder.btnAdd.setVisibility(View.GONE);
                holder.panelStepper.setVisibility(View.VISIBLE);
                holder.tvQty.setText(String.valueOf(baseCartItem.qty));
                final String cartKey = baseCartItem.getKey();
                holder.btnMinus.setOnClickListener(v -> {
                    CartItem live = cartState.findByKey(cartKey);
                    if (live != null) listener.onInlineDelta(item, live, live.qty - 1);
                });
                holder.btnPlus.setOnClickListener(v -> {
                    CartItem live = cartState.findByKey(cartKey);
                    if (live != null) listener.onInlineDelta(item, live, live.qty + 1);
                });
            } else {
                holder.panelStepper.setVisibility(View.GONE);
                holder.btnAdd.setVisibility(View.VISIBLE);
                holder.btnAdd.setEnabled(singleUnit != null);
                holder.btnAdd.setAlpha(singleUnit != null ? 1f : 0.4f);
            }
            View.OnClickListener addAction = v -> {
                if (singleUnit != null) listener.onUnitAddClicked(item, singleUnit);
            };
            holder.cardRoot.setOnClickListener(addAction);
            holder.btnAdd.setOnClickListener(addAction);
        }
    }

    private void bindStockLabel(@NonNull Context ctx, @NonNull TextView tv, @NonNull ProductWithUnits item) {
        int stock = item.product.stockQty;
        String baseLower = item.product.baseUnit.toLowerCase(Locale.ROOT);
        if (stock <= 0) {
            tv.setText("Stok habis");
            tv.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
        } else if (stock <= item.product.minStock) {
            tv.setText("Stok tipis · " + stock + " " + baseLower);
            tv.setTextColor(ctx.getColor(R.color.dokan_warning));
        } else {
            tv.setText("Stok " + stock + " " + baseLower);
            tv.setTextColor(ctx.getColor(R.color.dokan_muted));
        }
    }

    /**
     * Merender maksimal 2 tombol satuan utama berdampingan (atau bertumpuk bila kartu Grid sempit / harga panjang)
     * plus akses "Satuan lain" untuk produk dengan > 2 satuan.
     */
    private void bindMultiUnitButtons(
            @NonNull Context ctx,
            @NonNull LinearLayout container,
            @NonNull TextView btnMoreUnits,
            @NonNull ProductWithUnits item,
            boolean inGrid) {
        float d = ctx.getResources().getDisplayMetrics().density;
        float fontScale = ctx.getResources().getConfiguration().fontScale;
        int usedBase = cartState.baseUnitsInCartForProduct(item.product.productId);
        int availBase = Math.max(0, item.product.stockQty - usedBase);

        int shownCount = Math.min(2, item.units.size());
        boolean hasLongPrice = false;
        for (int i = 0; i < shownCount; i++) {
            if (CurrencyFormatter.formatRupiah(item.units.get(i).unitPrice).length() >= 11) {
                hasLongPrice = true;
            }
        }
        boolean stackVertically = inGrid && (compactGridColumns || fontScale > 1.08f || hasLongPrice);
        container.setOrientation(stackVertically ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        container.removeAllViews();

        int gap = (int) ((inGrid ? 6 : 8) * d);
        int hPad = (int) ((inGrid ? 8 : 12) * d);
        int vPad = (int) ((inGrid ? 7 : 8) * d);
        int minH = (int) ((inGrid ? 48 : 52) * d);

        for (int i = 0; i < shownCount; i++) {
            ProductUnitEntity u = item.units.get(i);
            CartItem ci = cartState.findByKey(item.product.productId + "::" + u.unitId);
            boolean activeInCart = ci != null;
            boolean canAdd = availBase >= u.conversionQty;

            LinearLayout tile = new LinearLayout(ctx);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_VERTICAL);
            tile.setMinimumHeight(minH);
            tile.setPadding(hPad, vPad, hPad, vPad);
            tile.setBackgroundResource(activeInCart
                    ? R.drawable.bg_kasa_unit_selected
                    : R.drawable.bg_kasa_unit_unselected);
            tile.setClickable(canAdd);
            tile.setFocusable(canAdd);
            tile.setEnabled(canAdd);
            tile.setAlpha(canAdd ? 1f : 0.45f);

            LinearLayout.LayoutParams lp;
            if (stackVertically) {
                lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.topMargin = gap;
            } else {
                lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) lp.setMarginStart(gap);
            }
            tile.setLayoutParams(lp);

            TextView tvTop = new TextView(ctx);
            tvTop.setMaxLines(1);
            tvTop.setEllipsize(TextUtils.TruncateAt.END);
            tvTop.setTextSize(inGrid ? 12f : 13f);
            tvTop.setTypeface(null, Typeface.BOLD);
            if (activeInCart) {
                tvTop.setText(ci.qty + " " + u.unitName);
                tvTop.setTextColor(ctx.getColor(R.color.dokan_text));
            } else {
                SpannableString label = new SpannableString("+ " + u.unitName);
                label.setSpan(new ForegroundColorSpan(ctx.getColor(R.color.kasa_accent)),
                        0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                label.setSpan(new ForegroundColorSpan(ctx.getColor(R.color.dokan_text)),
                        1, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                tvTop.setText(label);
            }

            TextView tvPrice = new TextView(ctx);
            tvPrice.setMaxLines(1);
            tvPrice.setEllipsize(TextUtils.TruncateAt.END);
            tvPrice.setFontFeatureSettings("tnum");
            tvPrice.setTextSize(inGrid ? 12f : 13f);
            tvPrice.setTypeface(null, Typeface.BOLD);
            tvPrice.setTextColor(ctx.getColor(R.color.dokan_text));
            String priceText = activeInCart && ci.qty > 1
                    ? (ci.qty + " × " + CurrencyFormatter.formatRupiah(u.unitPrice))
                    : CurrencyFormatter.formatRupiah(u.unitPrice);
            tvPrice.setText(priceText);

            tile.addView(tvTop);
            tile.addView(tvPrice);
            tile.setContentDescription("Tambah 1 " + u.unitName + " " + item.product.name
                    + " harga " + CurrencyFormatter.formatRupiah(u.unitPrice));
            tile.setOnClickListener(v -> listener.onUnitAddClicked(item, u));
            container.addView(tile);
        }

        if (item.units.size() > 2) {
            int extraCount = item.units.size() - 2;
            btnMoreUnits.setVisibility(View.VISIBLE);
            if (extraCount == 1) {
                ProductUnitEntity third = item.units.get(2);
                btnMoreUnits.setText("Satuan lain: " + third.unitName
                        + " · " + CurrencyFormatter.formatRupiah(third.unitPrice));
            } else {
                btnMoreUnits.setText("Satuan lain (+" + extraCount + ")");
            }
            btnMoreUnits.setOnClickListener(v -> listener.onMoreUnitsClicked(item));
        } else {
            btnMoreUnits.setVisibility(View.GONE);
            btnMoreUnits.setOnClickListener(null);
        }
    }

    @Nullable
    private CartItem findBaseCartItem(@NonNull ProductWithUnits item) {
        ProductUnitEntity base = item.getBaseUnitEntry();
        if (base == null) return null;
        return cartState.findByKey(item.product.productId + "::" + base.unitId);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class ListVH extends RecyclerView.ViewHolder {
        final View rowMain;
        final ImageView ivPhoto;
        final TextView tvName;
        final TextView tvStockBadge;
        final TextView tvPrice;
        final View panelSingleAction;
        final TextView btnAdd;
        final View panelStepper;
        final TextView btnTileMinus;
        final TextView tvTileQty;
        final TextView btnTilePlus;
        final View panelMultiUnits;
        final LinearLayout containerInlineUnits;
        final TextView btnMoreUnits;

        ListVH(@NonNull View itemView) {
            super(itemView);
            rowMain = itemView.findViewById(R.id.rowProductMain);
            ivPhoto = itemView.findViewById(R.id.ivProdPhoto);
            tvName = itemView.findViewById(R.id.tvProdName);
            tvStockBadge = itemView.findViewById(R.id.tvProdStockBadge);
            tvPrice = itemView.findViewById(R.id.tvProdPrice);
            panelSingleAction = itemView.findViewById(R.id.panelSingleAction);
            btnAdd = itemView.findViewById(R.id.btnAddProduct);
            panelStepper = itemView.findViewById(R.id.panelInlineStepper);
            btnTileMinus = itemView.findViewById(R.id.btnTileMinus);
            tvTileQty = itemView.findViewById(R.id.tvTileQty);
            btnTilePlus = itemView.findViewById(R.id.btnTilePlus);
            panelMultiUnits = itemView.findViewById(R.id.panelMultiUnits);
            containerInlineUnits = itemView.findViewById(R.id.containerInlineUnits);
            btnMoreUnits = itemView.findViewById(R.id.btnMoreUnits);
        }
    }

    static final class GridVH extends RecyclerView.ViewHolder {
        final View cardRoot;
        final ImageView ivPhoto;
        final View panelNoPhoto;
        final TextView tvSizeCue;
        final TextView tvNoPhotoStock;
        final TextView tvName;
        final TextView tvStock;
        final View panelSingleUnit;
        final TextView tvPrice;
        final TextView btnAdd;
        final View panelStepper;
        final TextView btnMinus;
        final TextView tvQty;
        final TextView btnPlus;
        final View panelMultiUnits;
        final LinearLayout containerUnits;
        final TextView btnMoreUnits;

        GridVH(@NonNull View itemView) {
            super(itemView);
            cardRoot = itemView.findViewById(R.id.cardGridRoot);
            ivPhoto = itemView.findViewById(R.id.ivGridPhoto);
            panelNoPhoto = itemView.findViewById(R.id.panelGridNoPhoto);
            tvSizeCue = itemView.findViewById(R.id.tvGridSizeCue);
            tvNoPhotoStock = itemView.findViewById(R.id.tvGridNoPhotoStock);
            tvName = itemView.findViewById(R.id.tvGridName);
            tvStock = itemView.findViewById(R.id.tvGridStock);
            panelSingleUnit = itemView.findViewById(R.id.panelGridSingleUnit);
            tvPrice = itemView.findViewById(R.id.tvGridPrice);
            btnAdd = itemView.findViewById(R.id.btnGridAdd);
            panelStepper = itemView.findViewById(R.id.panelGridStepper);
            btnMinus = itemView.findViewById(R.id.btnGridMinus);
            tvQty = itemView.findViewById(R.id.tvGridQty);
            btnPlus = itemView.findViewById(R.id.btnGridPlus);
            panelMultiUnits = itemView.findViewById(R.id.panelGridMultiUnits);
            containerUnits = itemView.findViewById(R.id.containerGridUnits);
            btnMoreUnits = itemView.findViewById(R.id.btnGridMoreUnits);
        }
    }
}
