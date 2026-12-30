package com.nata.pos.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.nata.pos.core.util.ProductWorkbook;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ProductWorkbookTest {
    private final Context context = ApplicationProvider.getApplicationContext();

    private static void entry(ZipOutputStream zip, String name, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static ByteArrayInputStream workbook(String extra) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            entry(zip, "xl/workbook.xml", "<workbook xmlns:r='urn:test'><sheets><sheet r:id='r3'/></sheets></workbook>");
            entry(zip, "xl/_rels/workbook.xml.rels", "<Relationships><Relationship Id='r3' Target='/xl/worksheets/sheet3.xml'/></Relationships>");
            entry(zip, "xl/sharedStrings.xml", "<sst><si><r><t>Teh </t></r><r><t>Melati</t></r></si></sst>");
            entry(zip, "xl/worksheets/sheet3.xml", "<worksheet><sheetData><row>"
                    + "<c r='A1' t='s'><v>0</v></c><c r='B1' t='inlineStr'><is><t>00123</t></is></c>"
                    + "<c r='D1' t='inlineStr'><is><t>Pcs</t></is></c><c r='E1'><v>1200.0</v></c>"
                    + "<c r='F1'><v>2.5E3</v></c>" + extra + "<c r='I1'><v>43831</v></c>"
                    + "</row></sheetData></worksheet>");
        }
        return new ByteArrayInputStream(bytes.toByteArray());
    }

    @Test
    public void readsSparseCellsTextBarcodesAndExcelDates() throws Exception {
        var rows = ProductWorkbook.read(workbook(""), context.getCacheDir(), 10000);
        assertEquals(1, rows.size());
        assertEquals(Arrays.asList("Teh Melati", "00123", "", "Pcs", "1200", "2500", "", "", "2020-01-01"), rows.get(0));
    }

    @Test
    public void refusesOversizeFormulaAndFractionalAmounts() {
        assertThrows(IOException.class, () -> ProductWorkbook.read(workbook(""), context.getCacheDir(), 8));
        assertThrows(IOException.class, () -> ProductWorkbook.read(workbook("<c r='G1'><f>A1</f></c>"), context.getCacheDir(), 10000));
        assertThrows(IOException.class, () -> ProductWorkbook.read(workbook("<c r='G1'><v>1.5</v></c>"), context.getCacheDir(), 10000));
    }
}
