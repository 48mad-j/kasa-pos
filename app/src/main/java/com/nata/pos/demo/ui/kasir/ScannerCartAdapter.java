package com.nata.pos.demo.ui.kasir;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.nata.pos.core.domain.CartItem;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Adapter tabel transaksi Mode Pemindai (acuan 08):
 * menyorot baris terakhir dipindai / dipilih dengan warna jingga muda (#FFE6D5).
 */
final class ScannerCartAdapter extends RecyclerView.Adapter<ScannerCartAdapter.VH> {
    interface Listener {
        void onRowSelected(@NonNull CartItem item);
    }

    private final List<CartItem> items = new ArrayList<>();
    private final Listener listener;
    @Nullable private String selectedKey;

    ScannerCartAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    void submitList(@NonNull List<CartItem> next, @Nullable String activeKey) {
        items.clear();
        items.addAll(next);
        this.selectedKey = activeKey;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_scanner_row, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        CartItem item = items.get(position);
        Context ctx = holder.itemView.getContext();
        boolean isSelected = item.getKey().equals(selectedKey);

        holder.root.setBackgroundColor(ctx.getColor(
                isSelected ? R.color.dokan_primary_soft : R.color.dokan_panel));
        holder.tvName.setText(item.product.name);
        if (item.unit.conversionQty > 1) {
            holder.tvUnitMeta.setVisibility(View.VISIBLE);
            holder.tvUnitMeta.setText(item.unit.unitName + " isi " + item.unit.conversionQty
                    + " " + item.product.baseUnit.toLowerCase(Locale.ROOT));
        } else if (item.itemDiscount > 0L) {
            holder.tvUnitMeta.setVisibility(View.VISIBLE);
            holder.tvUnitMeta.setText("Diskon -" + CurrencyFormatter.formatRupiah(item.itemDiscount));
        } else {
            holder.tvUnitMeta.setVisibility(View.GONE);
        }

        holder.tvPrice.setText(CurrencyFormatter.formatRupiah(item.unit.unitPrice));
        holder.tvQty.setText(String.valueOf(item.qty));
        holder.tvSubtotal.setText(CurrencyFormatter.formatRupiah(item.getLineSubtotal()));

        holder.root.setOnClickListener(v -> listener.onRowSelected(item));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final View root;
        final TextView tvName;
        final TextView tvUnitMeta;
        final TextView tvPrice;
        final TextView tvQty;
        final TextView tvSubtotal;

        VH(@NonNull View itemView) {
            super(itemView);
            root = itemView.findViewById(R.id.rowScannerRoot);
            tvName = itemView.findViewById(R.id.tvScanRowName);
            tvUnitMeta = itemView.findViewById(R.id.tvScanRowUnitMeta);
            tvPrice = itemView.findViewById(R.id.tvScanRowPrice);
            tvQty = itemView.findViewById(R.id.tvScanRowQty);
            tvSubtotal = itemView.findViewById(R.id.tvScanRowSubtotal);
        }
    }
}
