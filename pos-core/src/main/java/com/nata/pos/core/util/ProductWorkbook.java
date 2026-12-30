package com.nata.pos.core.util;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads the first worksheet in the nine-column product template. */
public final class ProductWorkbook {
    private static final int MAX_ROWS = 20001;
    private static final int MAX_XML = 24 * 1024 * 1024;
    private static final long MAX_EXCEL_DATE_SERIAL = 2958465L; // 9999-12-31
    private final List<String> strings = new ArrayList<>();
    private final List<List<String>> rows = new ArrayList<>();
    private boolean date1904;
    private String sheetId;
    private String sheetPath;

    public static List<List<String>> read(InputStream source, File cacheDir, int maxBytes) throws Exception {
        File file = File.createTempFile("products-", ".xlsx", cacheDir);
        try {
            try (OutputStream out = Files.newOutputStream(file.toPath())) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = source.read(buffer)) != -1) {
                    maxBytes -= n;
                    if (maxBytes < 0) throw new IOException("Berkas Excel terlalu besar.");
                    out.write(buffer, 0, n);
                }
            }
            try (ZipFile book = new ZipFile(file)) {
                return new ProductWorkbook().parse(book);
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private List<List<String>> parse(ZipFile book) throws Exception {
        visit(book, "xl/workbook.xml", xml -> {
            if ("workbookPr".equals(xml.getName())) {
                String flag = xml.getAttributeValue(null, "date1904");
                date1904 = "1".equals(flag) || "true".equalsIgnoreCase(flag);
            }
            if ("sheet".equals(xml.getName()) && sheetId == null) {
                for (int i = 0; i < xml.getAttributeCount(); i++) {
                    if ("id".equals(xml.getAttributeName(i))) sheetId = xml.getAttributeValue(i);
                }
            }
        });
        visit(book, "xl/_rels/workbook.xml.rels", xml -> {
            if ("Relationship".equals(xml.getName()) && sheetId != null
                    && sheetId.equals(xml.getAttributeValue(null, "Id"))) {
                String path = xml.getAttributeValue(null, "Target");
                if (path != null) {
                    if (path.startsWith("/")) sheetPath = path.substring(1);
                    else if (path.startsWith("xl/")) sheetPath = path;
                    else sheetPath = "xl/" + path;
                }
            }
        });
        if (sheetPath == null || !sheetPath.startsWith("xl/worksheets/") || sheetPath.contains("..")) {
            throw new IOException("Lembar pertama harus berisi tabel barang.");
        }
        if (book.getEntry("xl/sharedStrings.xml") != null) {
            visit(book, "xl/sharedStrings.xml", xml -> {
                if ("si".equals(xml.getName())) {
                    if (strings.size() >= MAX_ROWS * 9) throw new IOException("Terlalu banyak sel teks.");
                    strings.add(value(xml, "si"));
                }
            });
        }
        visit(book, sheetPath, xml -> {
            if ("row".equals(xml.getName())) readRow(xml);
        });
        if (rows.isEmpty()) throw new IOException("Lembar pertama kosong.");
        return rows;
    }

    private interface Visitor {
        void start(XmlPullParser xml) throws Exception;
    }

    private static void visit(ZipFile book, String path, Visitor visitor) throws Exception {
        ZipEntry entry = book.getEntry(path);
        if (entry == null || entry.getSize() > MAX_XML) {
            throw new IOException("Struktur XLSX tidak valid atau lembar terlalu besar.");
        }
        try (InputStream input = new BoundedInputStream(book.getInputStream(entry), MAX_XML)) {
            XmlPullParser xml = Xml.newPullParser();
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
            xml.setInput(input, null);
            while (xml.nextToken() != XmlPullParser.END_DOCUMENT) {
                if (xml.getEventType() == XmlPullParser.DOCDECL) throw new IOException("DTD tidak didukung.");
                if (xml.getEventType() == XmlPullParser.START_TAG) visitor.start(xml);
            }
        }
    }

    /** Caps actual decompressed bytes to stop zip bombs and allow streamed ZIP entries with unknown size (-1). */
    private static final class BoundedInputStream extends FilterInputStream {
        private long remaining;

        BoundedInputStream(InputStream in, long maxBytes) {
            super(in);
            this.remaining = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1 && --remaining < 0) {
                throw new IOException("Isi XML XLSX melebihi batas ukuran aman.");
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                remaining -= n;
                if (remaining < 0) {
                    throw new IOException("Isi XML XLSX melebihi batas ukuran aman.");
                }
            }
            return n;
        }
    }

    private void readRow(XmlPullParser xml) throws Exception {
        String[] cells = new String[9];
        Arrays.fill(cells, "");
        int index = 0;
        boolean populated = false;
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.getEventType() == XmlPullParser.END_TAG && "row".equals(xml.getName())) break;
            if (xml.getEventType() != XmlPullParser.START_TAG || !"c".equals(xml.getName())) continue;
            String ref = xml.getAttributeValue(null, "r");
            String type = xml.getAttributeValue(null, "t");
            if (ref != null) {
                index = ref.length() > 1 && Character.isDigit(ref.charAt(1))
                        ? Character.toUpperCase(ref.charAt(0)) - 'A'
                        : 9;
            }
            String text = value(xml, "c");
            if (index < 0 || index >= cells.length) continue;
            if ("s".equals(type)) {
                if (text.isEmpty()) {
                    text = "";
                } else {
                    int sharedIdx;
                    try {
                        sharedIdx = Integer.parseInt(text);
                    } catch (NumberFormatException e) {
                        throw new IOException("Indeks teks tidak valid di sel " + ref + ".");
                    }
                    if (sharedIdx < 0 || sharedIdx >= strings.size()) {
                        throw new IOException("Referensi teks rusak di sel " + ref + ".");
                    }
                    text = strings.get(sharedIdx);
                }
            }
            if ("e".equals(type)) throw new IOException("Periksa sel " + ref + " yang berisi galat.");
            if (!text.isEmpty() && (type == null || "n".equals(type))) {
                if (text.length() > 48) throw new IOException("Angka terlalu panjang di " + ref);
                BigDecimal number;
                try {
                    number = new BigDecimal(text).stripTrailingZeros();
                } catch (NumberFormatException e) {
                    throw new IOException("Format angka tidak valid di sel " + ref + ".");
                }
                if (number.scale() > 0 || number.scale() < -20) {
                    throw new IOException("Gunakan bilangan bulat di " + ref);
                }
                if (index == 8) {
                    long day;
                    try {
                        day = number.longValueExact();
                    } catch (ArithmeticException e) {
                        throw new IOException("Tanggal kedaluwarsa tidak valid di sel " + ref + ".");
                    }
                    if (day < 0L || day > MAX_EXCEL_DATE_SERIAL) {
                        throw new IOException("Tanggal kedaluwarsa di luar rentang valid di sel " + ref + ".");
                    }
                    try {
                        LocalDate origin = date1904 ? LocalDate.of(1904, 1, 1)
                                : LocalDate.of(1899, 12, day < 60 ? 31 : 30);
                        text = origin.plusDays(day).toString();
                    } catch (DateTimeException e) {
                        throw new IOException("Tanggal kedaluwarsa tidak valid di sel " + ref + ".");
                    }
                } else text = number.toPlainString();
            }
            cells[index++] = text;
            populated |= !text.isEmpty();
        }
        if (populated) rows.add(Arrays.asList(cells));
        if (rows.size() > MAX_ROWS) throw new IOException("Maksimal 20.000 barang per impor.");
    }

    private static String value(XmlPullParser xml, String end) throws Exception {
        StringBuilder value = new StringBuilder();
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.getEventType() == XmlPullParser.END_TAG && end.equals(xml.getName())) break;
            if (xml.getEventType() != XmlPullParser.START_TAG) continue;
            if ("f".equals(xml.getName())) throw new IOException("Salin hasil rumus sebagai nilai sebelum mengimpor.");
            if ("v".equals(xml.getName()) || "t".equals(xml.getName())) value.append(xml.nextText());
            if (value.length() > 4096) throw new IOException("Isi sel terlalu panjang.");
        }
        return value.toString().trim();
    }
}
