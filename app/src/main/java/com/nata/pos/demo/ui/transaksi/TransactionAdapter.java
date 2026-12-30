package com.nata.pos.demo.ui.transaksi;

import android.content.Context;
import android.graphics.Paint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.repository.TransactionRepository;
import com.nata.pos.core.service.ReceiptFormatter;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.R;

import java.util.ArrayList;
import java.util.List;

/** Adapter kartu riwayat penjualan KASA dengan badge merah lembut untuk transaksi Kasbon. */
public class TransactionAdapter extends RecyclerView.Adapter<TransactionAdapter.VH> {
    public interface Listener {
        void onSelect(@NonNull TransactionRepository.TransactionSummary summary);
    }

    private final List<TransactionRepository.TransactionSummary> items = new ArrayList<>();
    private final Listener listener;
    @Nullable private String selectedTrxId = null;

    public TransactionAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void submitList(@NonNull List<TransactionRepository.TransactionSummary> next) {
        items.clear();
        items.addAll(next);
        notifyDataSetChanged();
    }

    public void setSelectedTrxId(@Nullable String trxId) {
        this.selectedTrxId = trxId;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_transaction, parent, false);
        return new VH(v);
    }

    public enum StatusKind {
        VOID,
        KASBON_UNPAID,
        KASBON_PAID,
        COMPLETED
    }

    @NonNull
    public static StatusKind resolveStatusKind(
            @NonNull com.nata.pos.core.data.local.entity.TransactionEntity trx,
            @Nullable com.nata.pos.core.data.local.entity.KasbonRecordEntity kasbon) {
        if (PosConstants.TransactionStatus.VOID.equals(trx.status)) {
            return StatusKind.VOID;
        }
        if (PosConstants.PaymentMethod.KASBON.equals(trx.paymentMethod)) {
            boolean paid = kasbon != null
                    && (PosConstants.KasbonStatus.LUNAS.equals(kasbon.status)
                            || kasbon.paidDebt >= kasbon.totalDebt);
            return paid ? StatusKind.KASBON_PAID : StatusKind.KASBON_UNPAID;
        }
        return StatusKind.COMPLETED;
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        TransactionRepository.TransactionSummary s = items.get(position);
        Context ctx = holder.itemView.getContext();

        holder.tvInvoice.setText(s.transaction.invoiceNo);
        holder.tvMeta.setText(ReceiptFormatter.formatReceiptTimestamp(s.transaction.trxDate)
                + " · Kasir: " + s.cashierName
                + " · " + s.itemCount + " item");

        StatusKind statusKind = resolveStatusKind(s.transaction, s.kasbon);
        boolean isVoid = statusKind == StatusKind.VOID;
        boolean isUnpaidKasbon = statusKind == StatusKind.KASBON_UNPAID;
        boolean isKasbonPaid = statusKind == StatusKind.KASBON_PAID;

        String method = s.transaction.paymentMethod;
        if (s.kasbon != null) {
            method += " · " + s.kasbon.customerName;
        }
        holder.tvMethod.setText(method);
        if (isUnpaidKasbon) {
            holder.tvMethod.setBackgroundResource(R.drawable.bg_badge_danger);
            holder.tvMethod.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
        } else {
            holder.tvMethod.setBackgroundResource(R.drawable.bg_dokan_input);
            holder.tvMethod.setTextColor(ctx.getColor(R.color.dokan_text));
        }

        holder.tvTotal.setText(CurrencyFormatter.formatRupiah(s.transaction.totalAmount));

        boolean isSelected = selectedTrxId != null && selectedTrxId.equals(s.transaction.trxId);
        holder.tvStatus.setText(isVoid ? "Void" : (isUnpaidKasbon ? "Kasbon" : (isKasbonPaid ? "Lunas" : "Selesai")));
        if (isVoid) {
            holder.tvStatus.setBackgroundResource(R.drawable.bg_badge_danger);
            holder.tvStatus.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
            holder.tvTotal.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
            holder.tvTotal.setPaintFlags(holder.tvTotal.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        } else if (isUnpaidKasbon) {
            holder.tvStatus.setBackgroundResource(R.drawable.bg_badge_danger);
            holder.tvStatus.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
            holder.tvTotal.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
            holder.tvTotal.setPaintFlags(holder.tvTotal.getPaintFlags() & (~Paint.STRIKE_THRU_TEXT_FLAG));
        } else {
            holder.tvStatus.setBackgroundResource(R.drawable.bg_badge_success);
            holder.tvStatus.setTextColor(ctx.getColor(R.color.dokan_success));
            holder.tvTotal.setTextColor(ctx.getColor(
                    isSelected ? R.color.dokan_primary_on_soft : R.color.dokan_primary));
            holder.tvTotal.setPaintFlags(holder.tvTotal.getPaintFlags() & (~Paint.STRIKE_THRU_TEXT_FLAG));
        }
        holder.tvMeta.setTextColor(ctx.getColor(
                isSelected ? R.color.dokan_muted_on_soft : R.color.dokan_muted));

        if (holder.itemView instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) holder.itemView;
            card.setCardBackgroundColor(ctx.getColor(
                    isSelected ? R.color.dokan_primary_soft : R.color.dokan_panel));
            card.setStrokeColor(ctx.getColor(
                    isSelected ? R.color.dokan_primary : R.color.dokan_border));
        }

        holder.itemView.setOnClickListener(v -> listener.onSelect(s));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView tvInvoice;
        final TextView tvStatus;
        final TextView tvMeta;
        final TextView tvMethod;
        final TextView tvTotal;

        VH(@NonNull View itemView) {
            super(itemView);
            tvInvoice = itemView.findViewById(R.id.tvTrxInvoice);
            tvStatus = itemView.findViewById(R.id.tvTrxStatus);
            tvMeta = itemView.findViewById(R.id.tvTrxMeta);
            tvMethod = itemView.findViewById(R.id.tvTrxMethod);
            tvTotal = itemView.findViewById(R.id.tvTrxTotal);
        }
    }
}
