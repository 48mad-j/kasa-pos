package com.nata.pos.demo.ui.kasir;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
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

/**
 * Adapter katalog Kasir seragam KASA POS untuk mode Daftar dan Grid.
 * - Produk 1 satuan: 1 ketuk tambah / stepper langsung.
 * - Produk multi-satuan & barang curah (1/4, 1/2, 1 Kg): tinggi kartu 100% seragam,
 *   menampilkan harga ringkas + label jumlah pilihan, dan membuka floating menu pilih satuan saat diketuk.
 */
public class KasirProductAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int VIEW_TYPE_LIST = 0;
    private static final int VIEW_TYPE_GRID = 1;

    public interface Listener {
        void onSingleUnitAdd(@NonNull ProductWithUnits product, @NonNull ProductUnitEntity unit);
        void onInlineDelta(@NonNull ProductWithUnits product, @NonNull CartItem cartItem, int nextQty);
        void onMultiUnitPickerClicked(@NonNull ProductWithUnits product);
    }

    private final List<ProductWithUnits> items = new ArrayList<>();
    private final Listener listener;
    private CartState cartState = new CartState();
    private boolean gridMode = false;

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

        bindStockLabel(ctx, holder.tvStockBadge, item);
        bindPriceAndHint(holder.tvPrice, holder.tvUnitHint, item);
        bindActionControls(
                item,
                holder.rowMain,
                holder.tvPrice,
                holder.btnAdd,
                holder.tvMultiBadge,
                holder.panelStepper,
                holder.btnTileMinus,
                holder.tvTileQty,
                holder.btnTilePlus);
    }

    private void bindGrid(@NonNull GridVH holder, @NonNull ProductWithUnits item) {
        Context ctx = holder.itemView.getContext();
        holder.tvName.setText(item.product.name);
        bindStockLabel(ctx, holder.tvStock, item);
        bindPriceAndHint(holder.tvPrice, holder.tvUnitHint, item);

        // Kotak tanpa foto hanya menampilkan cue ukuran/jenis (tanpa mengulang teks stok!)
        boolean isBulk = item.isBulkQuarterKg();
        boolean isMulti = item.units.size() > 1;
        if (isBulk) {
            holder.tvSizeCue.setText("Curah");
            holder.tvCueSub.setText("1/4 · 1/2 · 1 Kg");
            holder.tvCueSub.setVisibility(View.VISIBLE);
        } else {
            String sizeCue = StoreMediaHelper.extractPackageSizeCue(item.product.name);
            holder.tvSizeCue.setText(sizeCue != null ? sizeCue : item.product.baseUnit);
            if (isMulti) {
                holder.tvCueSub.setText(item.units.size() + " pilihan satuan");
                holder.tvCueSub.setVisibility(View.VISIBLE);
            } else {
                holder.tvCueSub.setVisibility(View.GONE);
            }
        }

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

        bindActionControls(
                item,
                holder.cardRoot,
                holder.tvPrice,
                holder.btnAdd,
                holder.tvMultiBadge,
                holder.panelStepper,
                holder.btnMinus,
                holder.tvQty,
                holder.btnPlus);
    }

    private void bindStockLabel(@NonNull Context ctx, @NonNull TextView tv, @NonNull ProductWithUnits item) {
        int stock = item.product.stockQty;
        String compact = item.getFormattedStockCompact();
        if (stock <= 0) {
            tv.setText("Stok habis");
            tv.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
        } else if (stock <= item.product.minStock) {
            tv.setText("Stok tipis · " + compact);
            tv.setTextColor(ctx.getColor(R.color.dokan_warning));
        } else {
            tv.setText("Stok " + compact);
            tv.setTextColor(ctx.getColor(R.color.dokan_muted));
        }
    }

    private void bindPriceAndHint(
            @NonNull TextView tvPrice,
            @NonNull TextView tvUnitHint,
            @NonNull ProductWithUnits item) {
        boolean isBulk = item.isBulkQuarterKg();
        boolean isMulti = item.units.size() > 1;
        if (isBulk) {
            ProductUnitEntity kgUnit = item.findUnitByConversion(4);
            long kgPrice = kgUnit != null ? kgUnit.unitPrice : (item.product.sellPrice * 4L);
            tvPrice.setText(CurrencyFormatter.formatRupiah(kgPrice) + "/Kg");
            tvUnitHint.setText("Pilih 1/4 · 1/2 · 1 Kg");
            tvUnitHint.setVisibility(View.VISIBLE);
        } else if (isMulti) {
            tvPrice.setText(CurrencyFormatter.formatRupiah(item.product.sellPrice));
            tvUnitHint.setText(item.units.size() + " satuan · ketuk");
            tvUnitHint.setVisibility(View.VISIBLE);
        } else {
            tvPrice.setText(CurrencyFormatter.formatRupiah(item.product.sellPrice));
            tvUnitHint.setVisibility(View.GONE);
        }
    }

    private void bindActionControls(
            @NonNull ProductWithUnits item,
            @NonNull View rootClickTarget,
            @NonNull TextView tvPrice,
            @NonNull TextView btnAdd,
            @NonNull TextView tvMultiBadge,
            @NonNull View panelStepper,
            @NonNull TextView btnMinus,
            @NonNull TextView tvQty,
            @NonNull TextView btnPlus) {
        int stock = item.product.stockQty;
        boolean isMulti = item.units.size() > 1;

        if (stock <= 0) {
            tvPrice.setAlpha(0.55f);
            panelStepper.setVisibility(View.GONE);
            tvMultiBadge.setVisibility(View.GONE);
            btnAdd.setVisibility(View.VISIBLE);
            btnAdd.setEnabled(false);
            btnAdd.setAlpha(0.4f);
            rootClickTarget.setOnClickListener(null);
            btnAdd.setOnClickListener(null);
            tvMultiBadge.setOnClickListener(null);
            return;
        }

        tvPrice.setAlpha(1f);

        if (isMulti) {
            panelStepper.setVisibility(View.GONE);
            int totalQtyInCart = countQtyInCartForProduct(item.product.productId);
            if (totalQtyInCart > 0) {
                btnAdd.setVisibility(View.GONE);
                tvMultiBadge.setVisibility(View.VISIBLE);
                tvMultiBadge.setText(totalQtyInCart + "x");
                tvMultiBadge.setContentDescription("Ubah pilihan satuan " + item.product.name);
            } else {
                tvMultiBadge.setVisibility(View.GONE);
                btnAdd.setVisibility(View.VISIBLE);
                btnAdd.setEnabled(true);
                btnAdd.setAlpha(1f);
                btnAdd.setContentDescription("Pilih takaran atau satuan " + item.product.name);
            }
            View.OnClickListener openPicker = v -> listener.onMultiUnitPickerClicked(item);
            rootClickTarget.setOnClickListener(openPicker);
            btnAdd.setOnClickListener(openPicker);
            tvMultiBadge.setOnClickListener(openPicker);
            return;
        }

        // Produk 1 satuan: + langsung atau stepper -/+ inline
        tvMultiBadge.setVisibility(View.GONE);
        ProductUnitEntity singleUnit = item.units.isEmpty() ? null : item.units.get(0);
        CartItem baseCartItem = findBaseCartItem(item);
        if (baseCartItem != null) {
            btnAdd.setVisibility(View.GONE);
            panelStepper.setVisibility(View.VISIBLE);
            tvQty.setText(String.valueOf(baseCartItem.qty));
            final String cartKey = baseCartItem.getKey();
            btnMinus.setOnClickListener(v -> {
                CartItem live = cartState.findByKey(cartKey);
                if (live != null) listener.onInlineDelta(item, live, live.qty - 1);
            });
            btnPlus.setOnClickListener(v -> {
                CartItem live = cartState.findByKey(cartKey);
                if (live != null) listener.onInlineDelta(item, live, live.qty + 1);
            });
        } else {
            panelStepper.setVisibility(View.GONE);
            btnAdd.setVisibility(View.VISIBLE);
            btnAdd.setEnabled(singleUnit != null);
            btnAdd.setAlpha(singleUnit != null ? 1f : 0.4f);
            btnAdd.setContentDescription("Tambah " + item.product.name + " ke keranjang");
        }
        View.OnClickListener addAction = v -> {
            if (singleUnit != null) listener.onSingleUnitAdd(item, singleUnit);
        };
        rootClickTarget.setOnClickListener(addAction);
        btnAdd.setOnClickListener(addAction);
    }

    private int countQtyInCartForProduct(@NonNull String productId) {
        int sum = 0;
        for (CartItem ci : cartState.items) {
            if (productId.equals(ci.product.productId)) {
                sum += ci.qty;
            }
        }
        return sum;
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
        final TextView tvUnitHint;
        final TextView btnAdd;
        final TextView tvMultiBadge;
        final View panelStepper;
        final TextView btnTileMinus;
        final TextView tvTileQty;
        final TextView btnTilePlus;

        ListVH(@NonNull View itemView) {
            super(itemView);
            rowMain = itemView.findViewById(R.id.rowProductMain);
            ivPhoto = itemView.findViewById(R.id.ivProdPhoto);
            tvName = itemView.findViewById(R.id.tvProdName);
            tvStockBadge = itemView.findViewById(R.id.tvProdStockBadge);
            tvPrice = itemView.findViewById(R.id.tvProdPrice);
            tvUnitHint = itemView.findViewById(R.id.tvProdUnitHint);
            btnAdd = itemView.findViewById(R.id.btnAddProduct);
            tvMultiBadge = itemView.findViewById(R.id.tvListMultiBadge);
            panelStepper = itemView.findViewById(R.id.panelInlineStepper);
            btnTileMinus = itemView.findViewById(R.id.btnTileMinus);
            tvTileQty = itemView.findViewById(R.id.tvTileQty);
            btnTilePlus = itemView.findViewById(R.id.btnTilePlus);
        }
    }

    static final class GridVH extends RecyclerView.ViewHolder {
        final View cardRoot;
        final ImageView ivPhoto;
        final View panelNoPhoto;
        final TextView tvSizeCue;
        final TextView tvCueSub;
        final TextView tvName;
        final TextView tvStock;
        final TextView tvPrice;
        final TextView tvUnitHint;
        final TextView btnAdd;
        final TextView tvMultiBadge;
        final View panelStepper;
        final TextView btnMinus;
        final TextView tvQty;
        final TextView btnPlus;

        GridVH(@NonNull View itemView) {
            super(itemView);
            cardRoot = itemView.findViewById(R.id.cardGridRoot);
            ivPhoto = itemView.findViewById(R.id.ivGridPhoto);
            panelNoPhoto = itemView.findViewById(R.id.panelGridNoPhoto);
            tvSizeCue = itemView.findViewById(R.id.tvGridSizeCue);
            tvCueSub = itemView.findViewById(R.id.tvGridCueSub);
            tvName = itemView.findViewById(R.id.tvGridName);
            tvStock = itemView.findViewById(R.id.tvGridStock);
            tvPrice = itemView.findViewById(R.id.tvGridPrice);
            tvUnitHint = itemView.findViewById(R.id.tvGridUnitHint);
            btnAdd = itemView.findViewById(R.id.btnGridAdd);
            tvMultiBadge = itemView.findViewById(R.id.tvGridMultiBadge);
            panelStepper = itemView.findViewById(R.id.panelGridStepper);
            btnMinus = itemView.findViewById(R.id.btnGridMinus);
            tvQty = itemView.findViewById(R.id.tvGridQty);
            btnPlus = itemView.findViewById(R.id.btnGridPlus);
        }
    }
}
