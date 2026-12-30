package com.nata.pos.demo.ui.transaksi;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.repository.TransactionRepository;
import com.nata.pos.core.service.ReceiptFormatter;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.demo.MainActivity;
import com.nata.pos.demo.R;
import com.nata.pos.demo.ui.common.KasaUiHelper;

import java.util.ArrayList;
import java.util.List;

/** Adapter kartu Buku Kasbon KASA: avatar inisial bulat & piutang merah lembut. */
public class KasbonAdapter extends RecyclerView.Adapter<KasbonAdapter.VH> {
    public interface Listener {
        void onPayInstallment(@NonNull TransactionRepository.KasbonWithDetails kasbon);
        void onViewDetails(@NonNull TransactionRepository.KasbonWithDetails kasbon);
    }

    private final List<TransactionRepository.KasbonWithDetails> items = new ArrayList<>();
    private final Listener listener;
    @Nullable private String selectedKasbonId = null;

    public KasbonAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void submitList(@NonNull List<TransactionRepository.KasbonWithDetails> next) {
        items.clear();
        items.addAll(next);
        notifyDataSetChanged();
    }

    public void setSelectedKasbonId(@Nullable String kasbonId) {
        this.selectedKasbonId = kasbonId;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_kasbon, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        TransactionRepository.KasbonWithDetails k = items.get(position);
        Context ctx = holder.itemView.getContext();

        if (holder.tvAvatar != null) {
            int[] pastel = KasaUiHelper.resolvePastelPair(ctx, k.record.customerName);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(pastel[0]);
            holder.tvAvatar.setBackground(circle);
            holder.tvAvatar.setTextColor(pastel[1]);
            holder.tvAvatar.setText(MainActivity.extractInitials(k.record.customerName));
        }

        holder.tvCustomer.setText(k.record.customerName);
        String phone = k.record.customerPhone != null ? " · " + k.record.customerPhone : "";
        holder.tvMeta.setText(k.transaction.invoiceNo
                + " · " + ReceiptFormatter.formatReceiptTimestamp(k.transaction.trxDate) + phone);
        holder.tvTotals.setText("Total " + CurrencyFormatter.formatRupiah(k.record.totalDebt)
                + " · Terbayar " + CurrencyFormatter.formatRupiah(k.record.paidDebt));

        int pct = k.record.totalDebt > 0L
                ? (int) Math.min(100L, Math.round(k.record.paidDebt * 100.0 / k.record.totalDebt))
                : 100;

        long remaining = k.getRemainingDebt();
        boolean isVoid = PosConstants.KasbonStatus.VOID.equals(k.record.status)
                || PosConstants.TransactionStatus.VOID.equals(k.transaction.status);
        boolean isLunas = !isVoid && (PosConstants.KasbonStatus.LUNAS.equals(k.record.status) || remaining == 0L);
        int progressColor;
        if (isVoid) {
            holder.tvStatus.setText("Void");
            holder.tvStatus.setBackgroundResource(R.drawable.bg_badge_danger);
            holder.tvStatus.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
            progressColor = ctx.getColor(R.color.dokan_muted);
            holder.tvRemaining.setText("Dibatalkan");
            holder.tvRemaining.setBackgroundResource(R.drawable.bg_dokan_input);
            holder.tvRemaining.setTextColor(ctx.getColor(R.color.dokan_muted));
            holder.btnPay.setVisibility(View.GONE);
        } else if (isLunas) {
            holder.tvStatus.setText("Lunas");
            holder.tvStatus.setBackgroundResource(R.drawable.bg_badge_success);
            holder.tvStatus.setTextColor(ctx.getColor(R.color.dokan_success));
            progressColor = ctx.getColor(R.color.dokan_success);
            holder.tvRemaining.setText("Lunas (Rp0)");
            holder.tvRemaining.setBackgroundResource(R.drawable.bg_badge_success);
            holder.tvRemaining.setTextColor(ctx.getColor(R.color.dokan_success));
            holder.btnPay.setVisibility(View.GONE);
        } else {
            holder.tvStatus.setText("Belum lunas · " + pct + "%");
            holder.tvStatus.setBackgroundResource(R.drawable.bg_badge_danger);
            holder.tvStatus.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
            progressColor = ctx.getColor(R.color.dokan_danger);
            holder.tvRemaining.setText("Sisa " + CurrencyFormatter.formatRupiah(remaining));
            holder.tvRemaining.setBackgroundResource(R.drawable.bg_badge_danger);
            holder.tvRemaining.setTextColor(ctx.getColor(R.color.dokan_danger_on_bg));
            holder.btnPay.setVisibility(View.VISIBLE);
        }
        holder.progressRepay.setProgressTintList(ColorStateList.valueOf(progressColor));
        holder.progressRepay.setProgress(pct);

        boolean isSelected = selectedKasbonId != null && selectedKasbonId.equals(k.record.kasbonId);
        int secondaryTextColor = ctx.getColor(isSelected ? R.color.dokan_muted_on_soft : R.color.dokan_muted);
        holder.tvMeta.setTextColor(secondaryTextColor);
        holder.tvTotals.setTextColor(secondaryTextColor);

        if (holder.itemView instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) holder.itemView;
            card.setCardBackgroundColor(ctx.getColor(
                    isSelected ? R.color.dokan_primary_soft : R.color.dokan_panel));
            card.setStrokeColor(ctx.getColor(
                    isSelected ? R.color.dokan_primary : R.color.dokan_border));
        }

        holder.btnPay.setOnClickListener(v -> listener.onPayInstallment(k));
        holder.itemView.setOnClickListener(v -> listener.onViewDetails(k));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        @Nullable final TextView tvAvatar;
        final TextView tvCustomer;
        final TextView tvStatus;
        final TextView tvMeta;
        final ProgressBar progressRepay;
        final TextView tvTotals;
        final TextView tvRemaining;
        final MaterialButton btnPay;

        VH(@NonNull View itemView) {
            super(itemView);
            tvAvatar = itemView.findViewById(R.id.tvKasbonAvatar);
            tvCustomer = itemView.findViewById(R.id.tvKasbonCustomer);
            tvStatus = itemView.findViewById(R.id.tvKasbonStatus);
            tvMeta = itemView.findViewById(R.id.tvKasbonMeta);
            progressRepay = itemView.findViewById(R.id.progressKasbonRepay);
            tvTotals = itemView.findViewById(R.id.tvKasbonTotals);
            tvRemaining = itemView.findViewById(R.id.tvKasbonRemaining);
            btnPay = itemView.findViewById(R.id.btnKasbonPay);
        }
    }
}
