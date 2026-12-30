package com.nata.pos.demo.ui.common;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import com.nata.pos.core.service.ProfitLossReportService;
import com.nata.pos.core.service.ReceiptFormatter;
import com.nata.pos.core.util.CurrencyFormatter;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Generator berkas ekspor nyata (A4 PDF via {@link PdfDocument} & CSV 3-Sheet UTF-8)
 * yang disimpan ke {@code cacheDir/exports/} dan dibagikan aman lewat {@link FileProvider}.
 */
public final class ReportPdfExporter {
    private static final int PAGE_WIDTH = 595;  // A4 72dpi
    private static final int PAGE_HEIGHT = 842;
    private static final int MARGIN = 40;

    private ReportPdfExporter() {}

    @NonNull
    public static Uri exportProfitLossPdf(
            @NonNull Context context,
            @NonNull ProfitLossReportService.MonthlyProfitLossReport report) throws Exception {
        File outDir = ensureExportDir(context);
        String safePeriod = report.periodLabel.replaceAll("[^A-Za-z0-9_-]", "_");
        File pdfFile = new File(outDir, "Laporan_Laba_Rugi_" + safePeriod + ".pdf");

        PdfDocument doc = new PdfDocument();
        try {
            Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            titlePaint.setColor(0xFF242321);
            titlePaint.setTextSize(16f);
            titlePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));

            Paint sectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            sectionPaint.setColor(0xFFC83200);
            sectionPaint.setTextSize(12f);
            sectionPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));

            Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            bodyPaint.setColor(0xFF242321);
            bodyPaint.setTextSize(10.5f);

            Paint mutedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            mutedPaint.setColor(0xFF69645E);
            mutedPaint.setTextSize(9.5f);

            Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            linePaint.setColor(0xFFE4DFDA);
            linePaint.setStrokeWidth(1f);

            int pageNum = 1;
            PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create());
            Canvas canvas = page.getCanvas();
            int y = MARGIN + 12;

            // Header Laporan
            String headerTitle = truncate(
                    "LAPORAN LABA / RUGI AKRUAL: " + report.storeName.toUpperCase(Locale.ROOT), 48);
            canvas.drawText(headerTitle, MARGIN, y, titlePaint);
            y += 18;
            canvas.drawText("Periode: " + report.periodLabel
                    + "   |   Selesai: " + report.completedCount
                    + "   |   VOID: " + report.voidedCount, MARGIN, y, mutedPaint);
            y += 12;
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint);
            y += 22;

            // Ringkasan Keuangan
            canvas.drawText("1. RINGKASAN LABA / RUGI AKRUAL", MARGIN, y, sectionPaint);
            y += 18;
            y = drawKeyValue(canvas, "Omzet Kotor (COMPLETED)", CurrencyFormatter.formatRupiah(report.grossRevenue), y, bodyPaint);
            y = drawKeyValue(canvas, "Total Diskon", "-" + CurrencyFormatter.formatRupiah(report.totalDiscount), y, bodyPaint);
            y = drawKeyValue(canvas, "Total HPP (Snapshot)", "-" + CurrencyFormatter.formatRupiah(report.totalHpp), y, bodyPaint);
            y = drawKeyValue(canvas, "LABA BERSIH AKRUAL", CurrencyFormatter.formatRupiah(report.netProfit), y, sectionPaint);
            y += 4;
            y = drawKeyValue(canvas, "Piutang Belum Tertagih (Kasbon, terpisah)",
                    CurrencyFormatter.formatRupiah(report.uncollectedReceivables)
                            + " (" + report.unpaidKasbons.size() + " pelanggan)", y, bodyPaint);
            y += 10;
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint);
            y += 22;

            // Rincian Mingguan
            canvas.drawText("2. LABA BERSIH MINGGUAN", MARGIN, y, sectionPaint);
            y += 18;
            for (ProfitLossReportService.WeeklyProfitBucket w : report.weeklyProfits) {
                String left = w.label + " (" + w.dayRangeLabel + ")";
                String right = "Omzet " + CurrencyFormatter.formatRupiah(w.revenue)
                        + "  |  Laba " + CurrencyFormatter.formatRupiah(w.profit);
                y = drawKeyValue(canvas, left, right, y, bodyPaint);
            }
            y += 10;
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint);
            y += 22;

            // Piutang Kasbon Belum Lunas
            canvas.drawText("3. PIUTANG KASBON BELUM LUNAS (" + report.unpaidKasbons.size() + ")", MARGIN, y, sectionPaint);
            y += 18;
            if (report.unpaidKasbons.isEmpty()) {
                canvas.drawText("Tidak ada piutang belum tertagih.", MARGIN, y, mutedPaint);
                y += 16;
            } else {
                for (ProfitLossReportService.ReportKasbonRow k : report.unpaidKasbons) {
                    if (y > PAGE_HEIGHT - MARGIN - 24) {
                        doc.finishPage(page);
                        pageNum++;
                        page = doc.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create());
                        canvas = page.getCanvas();
                        y = MARGIN + 12;
                    }
                    y = drawKeyValue(canvas,
                            truncate(k.customerName + " (" + k.invoiceNo + ")", 40),
                            "Sisa " + CurrencyFormatter.formatRupiah(k.remainingDebt),
                            y, bodyPaint);
                }
            }
            y += 10;
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint);
            y += 22;

            // Rincian Transaksi
            if (y > PAGE_HEIGHT - MARGIN - 60) {
                doc.finishPage(page);
                pageNum++;
                page = doc.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create());
                canvas = page.getCanvas();
                y = MARGIN + 12;
            }
            canvas.drawText("4. RINCIAN TRANSAKSI PERIODE INI (" + report.transactions.size() + ")", MARGIN, y, sectionPaint);
            y += 18;
            if (report.transactions.isEmpty()) {
                canvas.drawText("Belum ada transaksi pada periode ini.", MARGIN, y, mutedPaint);
            } else {
                for (ProfitLossReportService.ReportTransactionRow t : report.transactions) {
                    if (y > PAGE_HEIGHT - MARGIN - 24) {
                        doc.finishPage(page);
                        pageNum++;
                        page = doc.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create());
                        canvas = page.getCanvas();
                        y = MARGIN + 12;
                    }
                    String left = t.invoiceNo + " · " + ReceiptFormatter.formatReceiptTimestamp(t.trxDate)
                            + " · " + t.paymentMethod + " [" + t.status + "]";
                    String right = CurrencyFormatter.formatRupiah(t.totalAmount);
                    y = drawKeyValue(canvas, truncate(left, 56), right, y, bodyPaint);
                }
            }

            doc.finishPage(page);
            try (FileOutputStream out = new FileOutputStream(pdfFile)) {
                doc.writeTo(out);
                out.flush();
            }
        } finally {
            doc.close();
        }

        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", pdfFile);
    }

    @NonNull
    public static Uri exportThreeSheetCsvFile(
            @NonNull Context context,
            @NonNull String periodLabel,
            @NonNull String csvContent) throws Exception {
        File outDir = ensureExportDir(context);
        String safePeriod = periodLabel.replaceAll("[^A-Za-z0-9_-]", "_");
        File csvFile = new File(outDir, "Laporan_Excel_3Sheet_" + safePeriod + ".csv");
        try (FileOutputStream out = new FileOutputStream(csvFile)) {
            if (!csvContent.startsWith("\uFEFF")) {
                out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
            }
            out.write(csvContent.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", csvFile);
    }

    /** Menulis berkas backup JSON ke cache FileProvider (mencegah TransactionTooLargeException saat Share). */
    @NonNull
    public static Uri exportBackupJsonFile(
            @NonNull Context context,
            @NonNull String fileName,
            @NonNull String jsonContent) throws Exception {
        File outDir = ensureExportDir(context);
        String safeName = fileName.replaceAll("[^A-Za-z0-9._-]", "_");
        if (!safeName.endsWith(".json")) safeName += ".json";
        File jsonFile = new File(outDir, safeName);
        try (FileOutputStream out = new FileOutputStream(jsonFile)) {
            out.write(jsonContent.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", jsonFile);
    }

    @NonNull
    private static File ensureExportDir(@NonNull Context context) {
        File dir = new File(context.getCacheDir(), "exports");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private static int drawKeyValue(
            @NonNull Canvas canvas,
            @NonNull String left,
            @NonNull String right,
            int y,
            @NonNull Paint paint) {
        canvas.drawText(left, MARGIN, y, paint);
        float rw = paint.measureText(right);
        canvas.drawText(right, PAGE_WIDTH - MARGIN - rw, y, paint);
        return y + 16;
    }

    @NonNull
    private static String truncate(@NonNull String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
