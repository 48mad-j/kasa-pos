package com.nata.pos.core.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.core.constants.PosConstants;
import com.nata.pos.core.data.local.entity.StoreEntity;
import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;
import com.nata.pos.core.data.repository.CheckoutRepository;
import com.nata.pos.core.util.CurrencyFormatter;
import com.nata.pos.core.util.TimeProvider;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pemformat nota teks WhatsApp (sesuai Spesifikasi Teknis Bab 5.3) dan
 * perintah ESC/POS printer thermal 58mm (32 karakter) / 80mm (48 karakter).
 */
public final class ReceiptFormatter {
    private static final String[] MONTHS_ID = {
        "Jan", "Feb", "Mar", "Apr", "Mei", "Jun",
        "Jul", "Agu", "Sep", "Okt", "Nov", "Des"
    };

    private ReceiptFormatter() {}

    /** Memformat timestamp ISO-8601 menjadi format lokal ringkas: {@code 25 Nov 2026 10:05}. */
    @NonNull
    public static String formatReceiptTimestamp(@Nullable String isoDate) {
        return formatReceiptTimestamp(isoDate, ZoneId.systemDefault());
    }

    @NonNull
    public static String formatReceiptTimestamp(@Nullable String isoDate, @NonNull ZoneId zoneId) {
        Instant parsed = TimeProvider.tryParseIso(isoDate);
        if (parsed == null) {
            return "-";
        }
        ZonedDateTime zdt = parsed.atZone(zoneId);
        return String.format(
                Locale.ROOT,
                "%02d %s %d %02d:%02d",
                zdt.getDayOfMonth(),
                MONTHS_ID[zdt.getMonthValue() - 1],
                zdt.getYear(),
                zdt.getHour(),
                zdt.getMinute());
    }

    @NonNull
    public static String formatPaymentSummary(@NonNull CheckoutRepository.CheckoutReceipt receipt) {
        TransactionEntity trx = receipt.transaction;
        if (PosConstants.PaymentMethod.TUNAI.equals(trx.paymentMethod)) {
            return "Tunai (Bayar "
                    + CurrencyFormatter.formatRupiah(trx.paidAmount)
                    + " | Kembali "
                    + CurrencyFormatter.formatRupiah(trx.changeAmount)
                    + ")";
        }
        if (PosConstants.PaymentMethod.TRANSFER.equals(trx.paymentMethod)) {
            return "Transfer Bank (Lunas)";
        }
        if (PosConstants.PaymentMethod.QRIS.equals(trx.paymentMethod)) {
            return "QRIS Statis (Lunas)";
        }
        if (PosConstants.PaymentMethod.KASBON.equals(trx.paymentMethod)) {
            if (receipt.kasbon != null) {
                long remaining = Math.max(0L, receipt.kasbon.totalDebt - receipt.kasbon.paidDebt);
                return "Kasbon — "
                        + receipt.kasbon.customerName
                        + " (Sisa "
                        + CurrencyFormatter.formatRupiah(remaining)
                        + ")";
            }
            return "Kasbon";
        }
        return trx.paymentMethod;
    }

    /** Template Nota Pelanggan WhatsApp resmi NATA POS. */
    @NonNull
    public static String formatWhatsAppReceipt(@NonNull CheckoutRepository.CheckoutReceipt receipt) {
        StoreEntity store = receipt.store;
        TransactionEntity trx = receipt.transaction;
        String safeStoreName = safeTrim(store.storeName).isEmpty() ? "TOKO" : safeTrim(store.storeName);
        String headerTitle = safeTrim(store.receiptHeader).isEmpty()
                ? safeStoreName.toUpperCase(Locale.ROOT)
                : safeTrim(store.receiptHeader);
        String footerText = safeTrim(store.receiptFooter).isEmpty()
                ? "Terima kasih telah berbelanja!"
                : safeTrim(store.receiptFooter);
        boolean isVoid = PosConstants.TransactionStatus.VOID.equals(trx.status);

        long totalItemDiscounts = 0L;
        for (TransactionItemEntity item : receipt.items) {
            totalItemDiscounts = Math.addExact(totalItemDiscounts, item.itemDiscount);
        }
        long totalDiscount = Math.addExact(trx.discountAmount, totalItemDiscounts);

        StringBuilder sb = new StringBuilder();
        sb.append('*').append(headerTitle).append("*\n");
        if (isVoid) {
            sb.append("*[STATUS: VOID - TRANSAKSI DIBATALKAN]*\n");
        }
        sb.append("No. Struk : ").append(trx.invoiceNo)
                .append(" | ").append(formatReceiptTimestamp(trx.trxDate)).append('\n');
        sb.append("Kasir     : ").append(receipt.cashierName).append('\n');
        sb.append("--------------------------------\n");

        for (TransactionItemEntity item : receipt.items) {
            String left = item.productNameSnapshot + " (" + item.qty + " " + item.unitNameSnapshot + ")";
            String right = CurrencyFormatter.formatRupiah(item.lineSubtotal);
            sb.append(left).append("  ").append(right).append('\n');
            if (item.itemDiscount > 0) {
                sb.append("  Diskon item: -")
                        .append(CurrencyFormatter.formatRupiah(item.itemDiscount))
                        .append('\n');
            }
        }

        sb.append("--------------------------------\n");
        sb.append("Subtotal  : ").append(CurrencyFormatter.formatRupiah(trx.subtotal)).append('\n');
        sb.append("Diskon    : ").append(CurrencyFormatter.formatRupiah(trx.discountAmount)).append('\n');
        if (totalItemDiscounts > 0) {
            sb.append("Hemat     : ").append(CurrencyFormatter.formatRupiah(totalDiscount))
                    .append(" (termasuk diskon item)\n");
        }
        sb.append("*TOTAL    : ").append(CurrencyFormatter.formatRupiah(trx.totalAmount)).append("*\n");
        sb.append("Metode    : ").append(formatPaymentSummary(receipt)).append('\n');
        if (isVoid && trx.voidReason != null && !trx.voidReason.trim().isEmpty()) {
            sb.append("Alasan Void: ").append(trx.voidReason.trim()).append('\n');
        }
        sb.append(footerText);
        return sb.toString();
    }

    /**
     * Menyusun pratinjau teks kertas thermal 58mm (32 kol) / 80mm (48 kol)
     * yang konsisten dengan payload ESC/POS (termasuk wrapping & watermark VOID).
     */
    @NonNull
    public static String formatThermalPreview(
            @NonNull CheckoutRepository.CheckoutReceipt receipt,
            @Nullable Integer paperSizeOverride) {
        int size = paperSizeOverride != null ? paperSizeOverride : receipt.store.paperSize;
        int width = size == PosConstants.PAPER_SIZE_80MM ? 48 : 32;
        String divider = repeatChar('-', width);
        TransactionEntity trx = receipt.transaction;
        boolean isVoid = PosConstants.TransactionStatus.VOID.equals(trx.status);

        String safeStoreName = safeTrim(receipt.store.storeName).isEmpty() ? "TOKO" : safeTrim(receipt.store.storeName);
        String header = safeTrim(receipt.store.receiptHeader).isEmpty()
                ? safeStoreName.toUpperCase(Locale.ROOT)
                : safeTrim(receipt.store.receiptHeader);
        String footer = safeTrim(receipt.store.receiptFooter).isEmpty()
                ? "Terima kasih telah berbelanja!"
                : safeTrim(receipt.store.receiptFooter);

        StringBuilder sb = new StringBuilder();
        for (String line : wrapText(header, width, 2)) {
            sb.append(line).append('\n');
        }
        String safeAddress = safeTrim(receipt.store.address);
        if (!safeAddress.isEmpty()) {
            for (String line : wrapText(safeAddress, width, 2)) {
                sb.append(line).append('\n');
            }
        }
        if (isVoid) {
            sb.append("[STATUS: VOID - DIBATALKAN]\n");
        }
        sb.append(divider).append('\n');
        for (String line : wrapText("No   : " + trx.invoiceNo, width, 2)) {
            sb.append(line).append('\n');
        }
        sb.append("Tgl  : ").append(formatReceiptTimestamp(trx.trxDate)).append('\n');
        for (String line : wrapText("Kasir: " + receipt.cashierName, width, 2)) {
            sb.append(line).append('\n');
        }
        sb.append(divider).append('\n');

        for (TransactionItemEntity item : receipt.items) {
            for (String nameLine : wrapText(item.productNameSnapshot, width, 2)) {
                sb.append(nameLine).append('\n');
            }
            String qtyPrice = item.qty + " " + item.unitNameSnapshot + " x "
                    + CurrencyFormatter.formatRupiah(item.sellPriceSnapshot);
            appendLeftRight(sb, qtyPrice, CurrencyFormatter.formatRupiah(item.lineSubtotal), width);
            if (item.itemDiscount > 0L) {
                appendLeftRight(sb, "  Diskon item", "-" + CurrencyFormatter.formatRupiah(item.itemDiscount), width);
            }
        }

        sb.append(divider).append('\n');
        appendLeftRight(sb, "Subtotal", CurrencyFormatter.formatRupiah(trx.subtotal), width);
        if (trx.discountAmount > 0L) {
            appendLeftRight(sb, "Diskon Nota", "-" + CurrencyFormatter.formatRupiah(trx.discountAmount), width);
        }
        appendLeftRight(sb, "TOTAL", CurrencyFormatter.formatRupiah(trx.totalAmount), width);
        appendLeftRight(sb, "Metode", trx.paymentMethod, width);
        if (PosConstants.PaymentMethod.TUNAI.equals(trx.paymentMethod)) {
            appendLeftRight(sb, "Bayar", CurrencyFormatter.formatRupiah(trx.paidAmount), width);
            appendLeftRight(sb, "Kembali", CurrencyFormatter.formatRupiah(trx.changeAmount), width);
        } else if (PosConstants.PaymentMethod.KASBON.equals(trx.paymentMethod) && receipt.kasbon != null) {
            appendLeftRight(sb, "Pelanggan", receipt.kasbon.customerName, width);
        }
        if (isVoid && trx.voidReason != null && !trx.voidReason.trim().isEmpty()) {
            for (String line : wrapText("Alasan Void: " + trx.voidReason.trim(), width, 2)) {
                sb.append(line).append('\n');
            }
        }
        sb.append(divider).append('\n');
        List<String> footerLines = wrapText(footer, width, 2);
        for (int i = 0; i < footerLines.size(); i++) {
            sb.append(footerLines.get(i));
            if (i + 1 < footerLines.size()) sb.append('\n');
        }
        return sb.toString();
    }

    private static void appendLeftRight(
            @NonNull StringBuilder sb,
            @NonNull String left,
            @NonNull String right,
            int width) {
        if (width <= 0) return;
        String cleanLeft = sanitizeAscii(left).trim();
        String cleanRight = sanitizeAscii(right).trim();
        if (cleanLeft.length() + cleanRight.length() + 1 <= width) {
            sb.append(cleanLeft)
                    .append(repeatChar(' ', width - cleanLeft.length() - cleanRight.length()))
                    .append(cleanRight)
                    .append('\n');
            return;
        }
        if (!cleanLeft.isEmpty()) {
            for (String line : wrapText(cleanLeft, width, 2)) {
                sb.append(line).append('\n');
            }
        }
        if (cleanRight.length() <= width) {
            sb.append(repeatChar(' ', width - cleanRight.length())).append(cleanRight).append('\n');
        } else {
            for (String line : wrapText(cleanRight, width, 2)) {
                sb.append(line).append('\n');
            }
        }
    }

    /**
     * Menghasilkan payload byte ESC/POS untuk printer thermal Bluetooth 58mm (32 char)
     * atau 80mm (48 char) dengan pemotongan nama produk maksimal 2 baris.
     */
    @NonNull
    public static byte[] buildEscPosBytes(
            @NonNull CheckoutRepository.CheckoutReceipt receipt,
            @Nullable Integer paperSizeOverride) {
        int size = paperSizeOverride != null ? paperSizeOverride : receipt.store.paperSize;
        int width = size == PosConstants.PAPER_SIZE_80MM ? 48 : 32;
        String divider = repeatChar('-', width);
        TransactionEntity trx = receipt.transaction;
        boolean isVoid = PosConstants.TransactionStatus.VOID.equals(trx.status);

        ByteArrayOutputStream out = new ByteArrayOutputStream(512);
        // ESC @ (Initialize printer)
        writeCmd(out, 0x1B, 0x40);

        String safeStoreName = safeTrim(receipt.store.storeName).isEmpty() ? "TOKO" : safeTrim(receipt.store.storeName);
        String header = safeTrim(receipt.store.receiptHeader).isEmpty()
                ? safeStoreName.toUpperCase(Locale.ROOT)
                : safeTrim(receipt.store.receiptHeader);

        setAlign(out, 1);
        setBold(out, true);
        for (String line : wrapText(header, width, 2)) {
            writeLine(out, line);
        }
        setBold(out, false);
        String safeAddress = safeTrim(receipt.store.address);
        if (!safeAddress.isEmpty()) {
            for (String line : wrapText(safeAddress, width, 2)) {
                writeLine(out, line);
            }
        }
        if (isVoid) {
            setBold(out, true);
            writeLine(out, "[STATUS: VOID - DIBATALKAN]");
            setBold(out, false);
        }
        writeLine(out, divider);

        setAlign(out, 0);
        for (String line : wrapText("No   : " + trx.invoiceNo, width, 2)) {
            writeLine(out, line);
        }
        writeLine(out, "Tgl  : " + formatReceiptTimestamp(trx.trxDate));
        for (String line : wrapText("Kasir: " + receipt.cashierName, width, 2)) {
            writeLine(out, line);
        }
        writeLine(out, divider);

        for (TransactionItemEntity item : receipt.items) {
            for (String nameLine : wrapText(item.productNameSnapshot, width, 2)) {
                writeLine(out, nameLine);
            }
            String qtyPrice = item.qty + " " + item.unitNameSnapshot + " x "
                    + CurrencyFormatter.formatRupiah(item.sellPriceSnapshot);
            String subtotalStr = CurrencyFormatter.formatRupiah(item.lineSubtotal);
            writeLeftRight(out, qtyPrice, subtotalStr, width);
            if (item.itemDiscount > 0) {
                writeLeftRight(out, "  Diskon item", "-" + CurrencyFormatter.formatRupiah(item.itemDiscount), width);
            }
        }

        writeLine(out, divider);
        writeLeftRight(out, "Subtotal", CurrencyFormatter.formatRupiah(trx.subtotal), width);
        if (trx.discountAmount > 0) {
            writeLeftRight(out, "Diskon Nota", "-" + CurrencyFormatter.formatRupiah(trx.discountAmount), width);
        }
        setBold(out, true);
        writeLeftRight(out, "TOTAL", CurrencyFormatter.formatRupiah(trx.totalAmount), width);
        setBold(out, false);
        writeLeftRight(out, "Metode", trx.paymentMethod, width);
        if (PosConstants.PaymentMethod.TUNAI.equals(trx.paymentMethod)) {
            writeLeftRight(out, "Bayar", CurrencyFormatter.formatRupiah(trx.paidAmount), width);
            writeLeftRight(out, "Kembali", CurrencyFormatter.formatRupiah(trx.changeAmount), width);
        } else if (PosConstants.PaymentMethod.KASBON.equals(trx.paymentMethod) && receipt.kasbon != null) {
            writeLeftRight(out, "Pelanggan", receipt.kasbon.customerName, width);
        }
        if (isVoid && trx.voidReason != null && !trx.voidReason.trim().isEmpty()) {
            for (String line : wrapText("Alasan Void: " + trx.voidReason.trim(), width, 2)) {
                writeLine(out, line);
            }
        }

        writeLine(out, divider);
        setAlign(out, 1);
        String footer = safeTrim(receipt.store.receiptFooter).isEmpty()
                ? "Terima kasih telah berbelanja!"
                : safeTrim(receipt.store.receiptFooter);
        for (String line : wrapText(footer, width, 2)) {
            writeLine(out, line);
        }

        // Feed 3 baris & partial cut (GS V 66 0)
        writeCmd(out, 0x0A, 0x0A, 0x0A, 0x1D, 0x56, 0x42, 0x00);
        return out.toByteArray();
    }

    static void writeLeftRight(
            @NonNull ByteArrayOutputStream out,
            @NonNull String left,
            @NonNull String right,
            int width) {
        if (width <= 0) return;
        String cleanLeft = sanitizeAscii(left).trim();
        String cleanRight = sanitizeAscii(right).trim();
        if (cleanLeft.length() + cleanRight.length() + 1 <= width) {
            writeLine(out, cleanLeft + repeatChar(' ', width - cleanLeft.length() - cleanRight.length()) + cleanRight);
            return;
        }
        // Jangan pernah memotong digit harga: tulis label/qty di baris 1, nominal kanan di baris 2
        if (!cleanLeft.isEmpty()) {
            for (String line : wrapText(cleanLeft, width, 2)) {
                writeLine(out, line);
            }
        }
        if (cleanRight.length() <= width) {
            writeLine(out, repeatChar(' ', width - cleanRight.length()) + cleanRight);
        } else {
            for (String line : wrapText(cleanRight, width, 2)) {
                writeLine(out, line);
            }
        }
    }

    @NonNull
    public static String leftRight(@NonNull String left, @NonNull String right, int width) {
        if (width <= 0) return "";
        String cleanLeft = sanitizeAscii(left);
        String cleanRight = sanitizeAscii(right);
        int space = width - cleanLeft.length() - cleanRight.length();
        if (space >= 1) {
            return cleanLeft + repeatChar(' ', space) + cleanRight;
        }
        int maxLeft = width - cleanRight.length() - 1;
        if (maxLeft <= 0) {
            return cleanRight.length() <= width ? cleanRight : cleanRight.substring(0, width);
        }
        return cleanLeft.substring(0, maxLeft) + " " + cleanRight;
    }

    @NonNull
    public static List<String> wrapText(@NonNull String text, int width, int maxLines) {
        List<String> result = new ArrayList<>();
        if (width <= 0 || maxLines <= 0) {
            return result;
        }
        String clean = sanitizeAscii(text).trim();
        if (clean.length() <= width) {
            result.add(clean);
            return result;
        }
        String remaining = clean;
        while (!remaining.isEmpty() && result.size() < maxLines) {
            if (remaining.length() <= width || result.size() == maxLines - 1) {
                result.add(remaining.length() <= width ? remaining : remaining.substring(0, width));
                break;
            }
            int breakAt = remaining.lastIndexOf(' ', width);
            if (breakAt <= 0) {
                breakAt = width;
            }
            result.add(remaining.substring(0, breakAt).trim());
            remaining = remaining.substring(breakAt).trim();
        }
        return result;
    }

    @NonNull
    public static String sanitizeAscii(@Nullable String input) {
        if (input == null) return "";
        String replaced = input
                .replace('\u2014', '-')
                .replace('\u2013', '-')
                .replace('\u00B7', '.')
                .replace('\u2018', '\'')
                .replace('\u2019', '\'')
                .replace('\u201C', '"')
                .replace('\u201D', '"')
                .replace('\n', ' ')
                .replace('\r', ' ')
                .replace('\t', ' ');
        StringBuilder sb = new StringBuilder(replaced.length());
        for (int i = 0; i < replaced.length(); i++) {
            char c = replaced.charAt(i);
            if (c >= 0x20 && c <= 0x7E) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    @NonNull
    static String safeTrim(@Nullable String raw) {
        return raw == null ? "" : raw.trim();
    }

    static void setAlign(@NonNull ByteArrayOutputStream out, int mode) {
        writeCmd(out, 0x1B, 0x61, mode); // 0=Left, 1=Center, 2=Right
    }

    static void setBold(@NonNull ByteArrayOutputStream out, boolean on) {
        writeCmd(out, 0x1B, 0x45, on ? 1 : 0);
    }

    static void writeLine(@NonNull ByteArrayOutputStream out, @NonNull String text) {
        byte[] encoded = sanitizeAscii(text).getBytes(StandardCharsets.ISO_8859_1);
        out.write(encoded, 0, encoded.length);
        out.write(0x0A);
    }

    static void writeCmd(@NonNull ByteArrayOutputStream out, int... bytes) {
        for (int b : bytes) {
            out.write(b & 0xFF);
        }
    }

    @NonNull
    static String repeatChar(char c, int count) {
        StringBuilder sb = new StringBuilder(Math.max(0, count));
        for (int i = 0; i < count; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}
