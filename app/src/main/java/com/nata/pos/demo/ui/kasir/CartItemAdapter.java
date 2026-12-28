package com.nata.pos.demo.ui.kasir;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.nata.pos.core.domain.CartItem;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.R;

import java.util.ArrayList;
import java.util.List;

/** Adapter baris item keranjang dengan stepper 44dp dan editor diskon inline tanpa popup. */
public class CartItemAdapter extends RecyclerView.Adapter<CartItemAdapter.VH> {
    public interface Listener {
        void onQtyChange(@NonNull CartItem item, int nextQty);
        boolean onApplyDiscount(@NonNull CartItem item, long discount);
    }

    private final List<CartItem> items = new ArrayList<>();
    private final Listener listener;
    @Nullable private String expandedDiscountKey = null;

    public CartItemAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void submitList(@NonNull List<CartItem> next) {
        items.clear();
        items.addAll(next);
        if (expandedDiscountKey != null) {
            boolean stillExists = false;
            for (CartItem ci : next) {
                if (expandedDiscountKey.equals(ci.getKey())) {
                    stillExists = true;
                    break;
                }
            }
            if (!stillExists) expandedDiscountKey = null;
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_cart, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        CartItem item = items.get(position);
        holder.tvName.setText(item.product.name + " (" + item.unit.unitName + ")");
        String meta = CurrencyFormatter.formatRupiah(item.unit.unitPrice) + " / " + item.unit.unitName;
        if (item.itemDiscount > 0L) {
            meta += " · Diskon -" + CurrencyFormatter.formatRupiah(item.itemDiscount);
        }
        holder.tvUnitPrice.setText(meta);
        holder.tvSubtotal.setText(CurrencyFormatter.formatRupiah(item.getLineSubtotal()));
        holder.tvQty.setText(String.valueOf(item.qty));

        boolean expanded = item.getKey().equals(expandedDiscountKey);
        holder.panelDiscount.setVisibility(expanded ? View.VISIBLE : View.GONE);
        holder.btnDiscount.setText(expanded
                ? "Tutup"
                : (item.itemDiscount > 0L ? "Diskon -" + CurrencyFormatter.formatRupiah(item.itemDiscount) : "Diskon"));

        final String itemKey = item.getKey();
        if (expanded) {
            if (!holder.etDiscount.hasFocus()) {
                holder.etDiscount.setText(String.valueOf(item.itemDiscount));
            }
            holder.btnApplyDiscount.setOnClickListener(v -> {
                CartItem live = findItemByKey(itemKey);
                if (live == null) return;
                String raw = holder.etDiscount.getText() != null ? holder.etDiscount.getText().toString().trim() : "0";
                Long parsed = CurrencyFormatter.parseRupiah(raw);
                long disc = parsed == null ? 0L : Math.max(0L, parsed);
                if (listener.onApplyDiscount(live, disc)) {
                    expandedDiscountKey = null;
                    notifyDataSetChanged();
                }
            });
        }

        holder.btnMinus.setOnClickListener(v -> {
            CartItem live = findItemByKey(itemKey);
            if (live != null) listener.onQtyChange(live, live.qty - 1);
        });
        holder.btnPlus.setOnClickListener(v -> {
            CartItem live = findItemByKey(itemKey);
            if (live != null) listener.onQtyChange(live, live.qty + 1);
        });
        holder.btnDiscount.setOnClickListener(v -> {
            expandedDiscountKey = expanded ? null : itemKey;
            notifyDataSetChanged();
        });
    }

    @Nullable
    private CartItem findItemByKey(@NonNull String key) {
        for (CartItem ci : items) {
            if (key.equals(ci.getKey())) return ci;
        }
        return null;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView tvName;
        final TextView tvUnitPrice;
        final TextView tvSubtotal;
        final TextView tvQty;
        final MaterialButton btnMinus;
        final MaterialButton btnPlus;
        final MaterialButton btnDiscount;
        final View panelDiscount;
        final TextInputEditText etDiscount;
        final MaterialButton btnApplyDiscount;

        VH(@NonNull View itemView) {
            super(itemView);
            tvName = itemView.findViewById(R.id.tvCartItemName);
            tvUnitPrice = itemView.findViewById(R.id.tvCartItemUnitPrice);
            tvSubtotal = itemView.findViewById(R.id.tvCartItemSubtotal);
            tvQty = itemView.findViewById(R.id.tvCartItemQty);
            btnMinus = itemView.findViewById(R.id.btnCartMinus);
            btnPlus = itemView.findViewById(R.id.btnCartPlus);
            btnDiscount = itemView.findViewById(R.id.btnCartItemDiscount);
            panelDiscount = itemView.findViewById(R.id.panelInlineItemDiscount);
            etDiscount = itemView.findViewById(R.id.etInlineItemDiscount);
            btnApplyDiscount = itemView.findViewById(R.id.btnApplyItemDiscount);
        }
    }
}
