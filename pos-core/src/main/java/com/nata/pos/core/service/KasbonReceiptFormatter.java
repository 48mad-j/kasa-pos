package com.nata.pos.core.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.repository.TransactionRepository;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.TimeProvider;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.Locale;

/**
 * Pemformat bukti pembayaran cicilan/pelunasan Kasbon untuk WhatsApp dan
 * printer thermal Bluetooth ESC/POS 58mm / 80mm.
 */
public final class KasbonReceiptFormatter {
    private KasbonReceiptFormatter() {}

    @Nullable
    private static TransactionRepository.KasbonPaymentDetail resolveLatestPayment(
            @NonNull TransactionRepository.KasbonWithDetails kasbon,
            @Nullable TransactionRepository.KasbonPaymentDetail explicit) {
        if (explicit != null) return explicit;
        if (kasbon.payments.isEmpty()) return null;
        TransactionRepository.KasbonPaymentDetail latest = kasbon.payments.get(0);
        Instant latestTime = TimeProvider.tryParseIso(latest.payment.paidAt);
        for (int i = 1; i < kasbon.payments.size(); i++) {
            TransactionRepository.KasbonPaymentDetail cand = kasbon.payments.get(i);
            Instant candTime = TimeProvider.tryParseIso(cand.payment.paidAt);
            if (candTime != null && (latestTime == null || candTime.isAfter(latestTime))) {
                latest = cand;
                latestTime = candTime;
            }
        }
        return latest;
    }

    @NonNull
    public static String formatPaymentProof(
            @NonNull String storeName,
            @NonNull TransactionRepository.KasbonWithDetails kasbon,
            @Nullable TransactionRepository.KasbonPaymentDetail latestPayment,
            @Nullable String footer) {
        KasbonRecordEntity rec = kasbon.record;
        TransactionRepository.KasbonPaymentDetail payment = resolveLatestPayment(kasbon, latestPayment);
        boolean isVoid = PosConstants.KasbonStatus.VOID.equals(rec.status)
                || PosConstants.TransactionStatus.VOID.equals(kasbon.transaction.status);
        boolean isLunas = !isVoid && (PosConstants.KasbonStatus.LUNAS.equals(rec.status)
                || kasbon.getRemainingDebt() == 0L);
        String safeFooter = (footer == null || footer.trim().isEmpty())
                ? "Terima kasih atas pembayaran Anda!"
                : footer.trim();
        String safeStore = ReceiptFormatter.safeTrim(storeName).isEmpty()
                ? "TOKO"
                : ReceiptFormatter.safeTrim(storeName);

        StringBuilder sb = new StringBuilder();
        sb.append("*BUKTI PEMBAYARAN KASBON — ")
                .append(safeStore.toUpperCase(Locale.ROOT))
                .append("*\n");
        if (isVoid) {
            sb.append("*[STATUS: VOID - KASBON DIBATALKAN]*\n");
        }
        sb.append("No. Struk : ").append(kasbon.transaction.invoiceNo).append('\n');
        sb.append("Pelanggan : ").append(rec.customerName).append('\n');
        if (rec.customerPhone != null && !rec.customerPhone.trim().isEmpty()) {
            sb.append("No. WA    : ").append(rec.customerPhone).append('\n');
        }
        if (rec.customerAddress != null && !rec.customerAddress.trim().isEmpty()) {
            sb.append("Alamat    : ").append(rec.customerAddress).append('\n');
        }
        sb.append("--------------------------------\n");

        if (payment != null) {
            sb.append("Bayar Cicilan : ")
                    .append(CurrencyFormatter.formatRupiah(payment.payment.amount))
                    .append(" (").append(payment.payment.paymentMethod).append(")\n");
            sb.append("Tanggal Bayar : ")
                    .append(ReceiptFormatter.formatReceiptTimestamp(payment.payment.paidAt))
                    .append('\n');
            sb.append("Diterima Oleh : ").append(payment.receivedByUserName).append('\n');
            if (payment.payment.note != null && !payment.payment.note.isEmpty()) {
                sb.append("Catatan       : ").append(payment.payment.note).append('\n');
            }
            sb.append("--------------------------------\n");
        }

        sb.append("Total Piutang : ").append(CurrencyFormatter.formatRupiah(rec.totalDebt)).append('\n');
        sb.append("Sudah Dibayar : ").append(CurrencyFormatter.formatRupiah(rec.paidDebt)).append('\n');
        if (isVoid) {
            sb.append("*STATUS       : VOID (Dibatalkan)*\n");
        } else if (isLunas) {
            sb.append("*STATUS       : LUNAS (Sisa Rp0)*\n");
        } else {
            sb.append("*SISA PIUTANG : ")
                    .append(CurrencyFormatter.formatRupiah(kasbon.getRemainingDebt()))
                    .append("*\n");
        }
        sb.append(safeFooter);
        return sb.toString();
    }

    @NonNull
    public static byte[] buildEscPosBytes(
            @NonNull StoreEntity store,
            @NonNull TransactionRepository.KasbonWithDetails kasbon,
            @Nullable TransactionRepository.KasbonPaymentDetail latestPayment,
            @Nullable Integer paperSizeOverride) {
        KasbonRecordEntity rec = kasbon.record;
        TransactionRepository.KasbonPaymentDetail payment = resolveLatestPayment(kasbon, latestPayment);
        boolean isVoid = PosConstants.KasbonStatus.VOID.equals(rec.status)
                || PosConstants.TransactionStatus.VOID.equals(kasbon.transaction.status);
        boolean isLunas = !isVoid && (PosConstants.KasbonStatus.LUNAS.equals(rec.status)
                || kasbon.getRemainingDebt() == 0L);

        int size = paperSizeOverride != null ? paperSizeOverride : store.paperSize;
        int width = size == PosConstants.PAPER_SIZE_80MM ? 48 : 32;
        String divider = ReceiptFormatter.repeatChar('-', width);

        ByteArrayOutputStream out = new ByteArrayOutputStream(512);
        ReceiptFormatter.writeCmd(out, 0x1B, 0x40);

        String safeStoreName = ReceiptFormatter.safeTrim(store.storeName).isEmpty()
                ? "TOKO"
                : ReceiptFormatter.safeTrim(store.storeName);
        String header = ReceiptFormatter.safeTrim(store.receiptHeader).isEmpty()
                ? safeStoreName.toUpperCase(Locale.ROOT)
                : ReceiptFormatter.safeTrim(store.receiptHeader);

        ReceiptFormatter.setAlign(out, 1);
        ReceiptFormatter.setBold(out, true);
        for (String line : ReceiptFormatter.wrapText(header, width, 2)) {
            ReceiptFormatter.writeLine(out, line);
        }
        ReceiptFormatter.setBold(out, false);
        String safeAddress = ReceiptFormatter.safeTrim(store.address);
        if (!safeAddress.isEmpty()) {
            for (String line : ReceiptFormatter.wrapText(safeAddress, width, 2)) {
                ReceiptFormatter.writeLine(out, line);
            }
        }
        ReceiptFormatter.writeLine(out, divider);
        ReceiptFormatter.setBold(out, true);
        ReceiptFormatter.writeLine(out, isVoid ? "BUKTI KASBON (VOID)" : "BUKTI BAYAR KASBON");
        ReceiptFormatter.setBold(out, false);
        ReceiptFormatter.writeLine(out, divider);

        ReceiptFormatter.setAlign(out, 0);
        for (String line : ReceiptFormatter.wrapText("No Nota  : " + kasbon.transaction.invoiceNo, width, 2)) {
            ReceiptFormatter.writeLine(out, line);
        }
        for (String line : ReceiptFormatter.wrapText("Pelanggan: " + rec.customerName, width, 2)) {
            ReceiptFormatter.writeLine(out, line);
        }
        if (payment != null) {
            ReceiptFormatter.writeLine(out, "Tgl Bayar: " + ReceiptFormatter.formatReceiptTimestamp(payment.payment.paidAt));
            for (String line : ReceiptFormatter.wrapText("Diterima : " + payment.receivedByUserName, width, 2)) {
                ReceiptFormatter.writeLine(out, line);
            }
        }
        ReceiptFormatter.writeLine(out, divider);

        if (payment != null) {
            ReceiptFormatter.setBold(out, true);
            ReceiptFormatter.writeLeftRight(out,
                    "BAYAR (" + payment.payment.paymentMethod + ")",
                    CurrencyFormatter.formatRupiah(payment.payment.amount),
                    width);
            ReceiptFormatter.setBold(out, false);
            if (payment.payment.note != null && !payment.payment.note.isEmpty()) {
                for (String line : ReceiptFormatter.wrapText("Cat: " + payment.payment.note, width, 2)) {
                    ReceiptFormatter.writeLine(out, line);
                }
            }
            ReceiptFormatter.writeLine(out, divider);
        }

        ReceiptFormatter.writeLeftRight(out, "Total Piutang", CurrencyFormatter.formatRupiah(rec.totalDebt), width);
        ReceiptFormatter.writeLeftRight(out, "Sudah Dibayar", CurrencyFormatter.formatRupiah(rec.paidDebt), width);
        ReceiptFormatter.setBold(out, true);
        if (isVoid) {
            ReceiptFormatter.writeLeftRight(out, "STATUS", "VOID", width);
        } else if (isLunas) {
            ReceiptFormatter.writeLeftRight(out, "STATUS", "LUNAS", width);
        } else {
            ReceiptFormatter.writeLeftRight(out, "SISA PIUTANG", CurrencyFormatter.formatRupiah(kasbon.getRemainingDebt()), width);
        }
        ReceiptFormatter.setBold(out, false);
        ReceiptFormatter.writeLine(out, divider);

        ReceiptFormatter.setAlign(out, 1);
        String footer = ReceiptFormatter.safeTrim(store.receiptFooter).isEmpty()
                ? "Terima kasih atas pembayaran Anda!"
                : ReceiptFormatter.safeTrim(store.receiptFooter);
        for (String line : ReceiptFormatter.wrapText(footer, width, 2)) {
            ReceiptFormatter.writeLine(out, line);
        }

        ReceiptFormatter.writeCmd(out, 0x0A, 0x0A, 0x0A, 0x1D, 0x56, 0x42, 0x00);
        return out.toByteArray();
    }
}
