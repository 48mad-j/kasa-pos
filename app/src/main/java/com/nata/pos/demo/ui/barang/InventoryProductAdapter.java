package com.nata.pos.demo.ui.barang;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.data.repository.InventoryRepository;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.MainActivity;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.KasaUiHelper;
import com.nata.pos.demo.ui.common.StoreMediaHelper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Adapter daftar Stok & Harga KASA:
 * - Thumbnail foto produk opsional dengan fallback inisial hangat 44dp
 * - Menampilkan Harga Jual & Harga Modal (Harga Modal disembunyikan otomatis untuk Role Kasir)
 * - Badge status stok, gauge, tombol + Stok cepat, dan laci 4 aksi (Stok Masuk, Retur, Edit, Arsip)
 */
public class InventoryProductAdapter extends RecyclerView.Adapter<InventoryProductAdapter.VH> {
    public interface Listener {
        void onStockIn(@NonNull ProductWithUnits item);
        void onReturn(@NonNull ProductWithUnits item);
        void onEdit(@NonNull ProductWithUnits item);
        void onArchiveToggle(@NonNull ProductWithUnits item);
    }

    private final List<ProductWithUnits> items = new ArrayList<>();
    private final Listener listener;
    @Nullable private String expandedProductId = null;
    private boolean showCostPrice = true;

    public InventoryProductAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void setShowCostPrice(boolean showCostPrice) {
        if (this.showCostPrice != showCostPrice) {
            this.showCostPrice = showCostPrice;
            notifyDataSetChanged();
        }
    }

    public void submitList(@NonNull List<ProductWithUnits> next) {
        items.clear();
        items.addAll(next);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_inventory_product, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        ProductWithUnits item = items.get(position);
        Context ctx = holder.itemView.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        boolean expanded = item.product.productId.equals(expandedProductId);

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

        if (holder.ivPhoto != null) {
            int thumbPx = Math.max(88, Math.round(44f * d * 2f));
            StoreMediaHelper.bindProductPhotoAsync(holder.ivPhoto, item.product.photoPath, thumbPx, loaded -> {
                holder.ivPhoto.setVisibility(loaded ? View.VISIBLE : View.GONE);
                if (holder.tvThumb != null) {
                    holder.tvThumb.setVisibility(loaded ? View.GONE : View.VISIBLE);
                }
            });
        }

        holder.tvName.setText(item.product.name);
        boolean isBulk = item.isBulkQuarterKg();
        ProductUnitEntity kgUnit = isBulk ? item.findUnitByConversion(4) : null;
        long displaySell = isBulk
                ? (kgUnit != null ? kgUnit.unitPrice : item.product.sellPrice * 4L)
                : item.product.sellPrice;
        long displayCost = isBulk ? (item.product.costPrice * 4L) : item.product.costPrice;
        String unitSuffix = isBulk ? "/Kg" : ("/" + item.product.baseUnit);

        if (showCostPrice) {
            if (isBulk) {
                holder.tvSellInfo.setText("Jual " + CurrencyFormatter.formatRupiah(displaySell) + "/Kg"
                        + " · Modal " + CurrencyFormatter.formatRupiah(displayCost) + "/Kg · Curah");
                long margin = displaySell - displayCost;
                holder.tvCostInfo.setText("Modal " + CurrencyFormatter.formatRupiah(displayCost)
                        + "/Kg · Jual " + CurrencyFormatter.formatRupiah(displaySell)
                        + "/Kg · Laba " + (margin >= 0 ? "+" : "") + CurrencyFormatter.formatRupiah(margin)
                        + "/Kg · Curah (1/4, 1/2, 1 Kg)");
            } else {
                holder.tvSellInfo.setText("Jual " + CurrencyFormatter.formatRupiah(displaySell)
                        + " · Modal " + CurrencyFormatter.formatRupiah(displayCost));
                long margin = displaySell - displayCost;
                holder.tvCostInfo.setText("Modal " + CurrencyFormatter.formatRupiah(displayCost)
                        + " · Jual " + CurrencyFormatter.formatRupiah(displaySell)
                        + unitSuffix
                        + " · Laba " + (margin >= 0 ? "+" : "") + CurrencyFormatter.formatRupiah(margin)
                        + " · " + item.units.size() + " satuan");
            }
        } else {
            holder.tvSellInfo.setText(item.product.category
                    + " · Jual " + CurrencyFormatter.formatRupiah(displaySell)
                    + unitSuffix + (isBulk ? " · Curah" : ""));
            holder.tvCostInfo.setText("Jual " + CurrencyFormatter.formatRupiah(displaySell)
                    + unitSuffix
                    + " · " + (isBulk ? "Curah (1/4, 1/2, 1 Kg)" : (item.units.size() + " satuan")));
        }

        String barcode = item.product.barcode != null && !item.product.barcode.isEmpty()
                ? "Barcode: " + item.product.barcode
                : "Barcode: -";
        holder.tvCatBarcode.setText(item.product.category + " · " + barcode);

        holder.tvStock.setText("Stok " + item.getFormattedStockBreakdown()
                + " (min. " + item.getFormattedMinStock() + ")");
        holder.tvExpandHint.setText(expanded ? "Tutup" : "Detail");

        int refMax = Math.max(20, Math.max(item.product.minStock * 3, item.product.stockQty));
        int pct = refMax > 0
                ? Math.min(100, Math.max(4, (int) Math.round(item.product.stockQty * 100.0 / refMax)))
                : 4;

        InventoryRepository.ExpiryStatus exp = InventoryRepository.evaluateExpiry(
                item.product.expiredDate, LocalDate.now(), 30);
        if (exp == InventoryRepository.ExpiryStatus.EXPIRED) {
            holder.tvExpiryTag.setVisibility(View.VISIBLE);
            holder.tvExpiryTag.setText("Kedaluwarsa: " + item.product.expiredDate + " (Lewat)");
            holder.tvExpiryTag.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
        } else if (exp == InventoryRepository.ExpiryStatus.NEAR_EXPIRY) {
            holder.tvExpiryTag.setVisibility(View.VISIBLE);
            holder.tvExpiryTag.setText("Kedaluwarsa segera: " + item.product.expiredDate);
            holder.tvExpiryTag.setTextColor(ctx.getColor(R.color.dokan_warning));
        } else if (item.product.expiredDate != null && !item.product.expiredDate.isEmpty()) {
            holder.tvExpiryTag.setVisibility(View.VISIBLE);
            holder.tvExpiryTag.setText("Kedaluwarsa: " + item.product.expiredDate);
            holder.tvExpiryTag.setTextColor(ctx.getColor(R.color.dokan_muted_on_soft));
        } else {
            holder.tvExpiryTag.setVisibility(View.GONE);
        }

        int progressColor;
        if (item.product.isArchived) {
            holder.tvBadge.setText("Terhapus");
            holder.tvBadge.setBackgroundResource(R.drawable.bg_dokan_input);
            holder.tvBadge.setTextColor(ctx.getColor(R.color.dokan_muted_on_soft));
            progressColor = ctx.getColor(R.color.dokan_muted);
            holder.btnQuickAction.setText("Pulihkan");
            holder.btnQuickAction.setOnClickListener(v -> listener.onArchiveToggle(item));
            if (holder.btnQuickEdit != null) {
                holder.btnQuickEdit.setVisibility(View.GONE);
            }
            holder.btnStockIn.setVisibility(View.GONE);
            holder.btnReturn.setVisibility(View.GONE);
            holder.btnArchiveToggle.setText("Pulihkan");
            holder.btnArchiveToggle.setIcon(null);
            holder.btnArchiveToggle.setBackgroundTintList(ColorStateList.valueOf(ctx.getColor(R.color.dokan_primary_soft)));
            holder.btnArchiveToggle.setTextColor(ctx.getColor(R.color.dokan_primary_on_soft));
        } else {
            holder.btnQuickAction.setText("+ Stok");
            holder.btnQuickAction.setOnClickListener(v -> listener.onStockIn(item));
            if (holder.btnQuickEdit != null) {
                holder.btnQuickEdit.setVisibility(View.VISIBLE);
                holder.btnQuickEdit.setContentDescription("Edit " + item.product.name);
                holder.btnQuickEdit.setOnClickListener(v -> listener.onEdit(item));
            }
            holder.btnStockIn.setVisibility(View.VISIBLE);
            holder.btnReturn.setVisibility(View.VISIBLE);
            holder.btnArchiveToggle.setText("Hapus");
            holder.btnArchiveToggle.setIconResource(R.drawable.ic_trash);
            holder.btnArchiveToggle.setIconTint(ColorStateList.valueOf(ctx.getColor(R.color.dokan_danger_on_bg)));
            holder.btnArchiveToggle.setBackgroundTintList(ColorStateList.valueOf(ctx.getColor(R.color.dokan_danger_bg)));
            holder.btnArchiveToggle.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));

            if (item.product.stockQty <= 0) {
                holder.tvBadge.setText("Habis");
                holder.tvBadge.setBackgroundResource(R.drawable.bg_badge_danger);
                holder.tvBadge.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
                progressColor = ctx.getColor(R.color.dokan_danger);
            } else if (item.product.stockQty <= item.product.minStock) {
                holder.tvBadge.setText("Tipis");
                holder.tvBadge.setBackgroundResource(R.drawable.bg_badge_warning);
                holder.tvBadge.setTextColor(ctx.getColor(R.color.dokan_warning));
                progressColor = ctx.getColor(R.color.dokan_warning);
            } else if (exp == InventoryRepository.ExpiryStatus.EXPIRED) {
                holder.tvBadge.setText("Kedaluwarsa");
                holder.tvBadge.setBackgroundResource(R.drawable.bg_badge_danger);
                holder.tvBadge.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
                progressColor = ctx.getColor(R.color.dokan_danger);
            } else if (exp == InventoryRepository.ExpiryStatus.NEAR_EXPIRY) {
                holder.tvBadge.setText("≤ 30 hari");
                holder.tvBadge.setBackgroundResource(R.drawable.bg_badge_warning);
                holder.tvBadge.setTextColor(ctx.getColor(R.color.dokan_warning));
                progressColor = ctx.getColor(R.color.dokan_warning);
            } else {
                holder.tvBadge.setText("Aman");
                holder.tvBadge.setBackgroundResource(R.drawable.bg_badge_success);
                holder.tvBadge.setTextColor(ctx.getColor(R.color.dokan_success));
                progressColor = ctx.getColor(R.color.dokan_success);
            }
        }

        holder.progressStock.setProgressTintList(ColorStateList.valueOf(progressColor));
        holder.progressStock.setProgress(pct);

        holder.panelDrawer.setVisibility(expanded ? View.VISIBLE : View.GONE);
        holder.cardRoot.setStrokeColor(ctx.getColor(
                expanded ? R.color.dokan_primary : R.color.dokan_border));

        holder.panelSummary.setOnClickListener(v -> {
            expandedProductId = expanded ? null : item.product.productId;
            notifyDataSetChanged();
        });
        holder.btnStockIn.setOnClickListener(v -> listener.onStockIn(item));
        holder.btnReturn.setOnClickListener(v -> listener.onReturn(item));
        holder.btnEdit.setOnClickListener(v -> listener.onEdit(item));
        holder.btnArchiveToggle.setOnClickListener(v -> listener.onArchiveToggle(item));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final MaterialCardView cardRoot;
        final View panelSummary;
        final View panelDrawer;
        @Nullable final ImageView ivPhoto;
        @Nullable final TextView tvThumb;
        final TextView tvName;
        final TextView tvBadge;
        final TextView tvCatBarcode;
        final TextView tvCostInfo;
        final TextView tvSellInfo;
        final TextView tvStock;
        final TextView tvExpandHint;
        final TextView tvExpiryTag;
        final ProgressBar progressStock;
        @Nullable final ImageButton btnQuickEdit;
        final MaterialButton btnQuickAction;
        final MaterialButton btnStockIn;
        final MaterialButton btnReturn;
        final MaterialButton btnEdit;
        final MaterialButton btnArchiveToggle;

        VH(@NonNull View itemView) {
            super(itemView);
            cardRoot = itemView.findViewById(R.id.cardInvRoot);
            panelSummary = itemView.findViewById(R.id.panelInvSummary);
            panelDrawer = itemView.findViewById(R.id.panelInvDrawer);
            ivPhoto = itemView.findViewById(R.id.ivInvPhoto);
            tvThumb = itemView.findViewById(R.id.tvInvThumb);
            tvName = itemView.findViewById(R.id.tvInvName);
            tvBadge = itemView.findViewById(R.id.tvInvStatusBadge);
            tvCatBarcode = itemView.findViewById(R.id.tvInvCategoryBarcode);
            tvCostInfo = itemView.findViewById(R.id.tvInvCostInfo);
            tvSellInfo = itemView.findViewById(R.id.tvInvSellInfo);
            tvStock = itemView.findViewById(R.id.tvInvStockBreakdown);
            tvExpandHint = itemView.findViewById(R.id.tvInvExpandHint);
            tvExpiryTag = itemView.findViewById(R.id.tvInvExpiryTag);
            progressStock = itemView.findViewById(R.id.progressInvStock);
            btnQuickEdit = itemView.findViewById(R.id.btnInvQuickEdit);
            btnQuickAction = itemView.findViewById(R.id.btnInvQuickAction);
            btnStockIn = itemView.findViewById(R.id.btnInvStockIn);
            btnReturn = itemView.findViewById(R.id.btnInvReturn);
            btnEdit = itemView.findViewById(R.id.btnInvEdit);
            btnArchiveToggle = itemView.findViewById(R.id.btnInvArchiveToggle);
        }
    }
}
