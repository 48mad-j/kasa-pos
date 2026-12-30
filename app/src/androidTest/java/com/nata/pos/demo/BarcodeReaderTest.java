package com.nata.pos.demo;

import static org.junit.Assert.assertEquals;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.common.InputImage;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class BarcodeReaderTest {
    @Test
    public void readsEan13WithBundledModel() throws Exception {
        String bars = "10100011010100111010111101111010001001011001101010100001010000101000010111010010000101100110101";
        Bitmap label = Bitmap.createBitmap(720, 320, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(label);
        canvas.drawColor(Color.WHITE);
        Paint ink = new Paint();
        ink.setColor(Color.BLACK);
        for (int i = 0; i < bars.length(); i++) {
            int left = 72 + i * 6;
            if (bars.charAt(i) == '1') canvas.drawRect(left, 24, left + 6, 296, ink);
        }
        try (BarcodeScanner scanner = BarcodeScanning.getClient()) {
            var codes = Tasks.await(scanner.process(InputImage.fromBitmap(label, 0)), 30, TimeUnit.SECONDS);
            assertEquals(1, codes.size());
            assertEquals("4006381333931", codes.get(0).getRawValue());
        }
    }
}
