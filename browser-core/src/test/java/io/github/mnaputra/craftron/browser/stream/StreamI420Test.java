package io.github.mnaputra.craftron.browser.stream;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamI420Test {

    @Test
    void scalesHiDpi1600x900BgraInto1280x720I420() {
        int srcW = 1600, srcH = 900;
        int dstW = 1280, dstH = 720;
        ByteBuffer src = ByteBuffer.allocateDirect(srcW * srcH * 4);
        // Left half red (R=220,G=40,B=40), right half blue (R=40,G=60,B=220)
        for (int y = 0; y < srcH; y++) {
            for (int x = 0; x < srcW; x++) {
                boolean left = x < srcW / 2;
                src.put((byte) (left ? 40 : 220));  // B
                src.put((byte) (left ? 40 : 60));   // G
                src.put((byte) (left ? 220 : 40));  // R
                src.put((byte) 0xFF);               // A
            }
        }
        src.flip();

        StreamI420 i420 = new StreamI420(dstW, dstH);
        i420.updateFromBgraScaled(src, srcW, srcH);

        byte[] packed = new byte[StreamI420.byteCount(dstW, dstH)];
        i420.writeTo(ByteBuffer.wrap(packed));
        assertEquals(StreamI420.byteCount(dstW, dstH), packed.length);

        ByteBuffer outBgra = ByteBuffer.allocateDirect(dstW * dstH * 4);
        StreamI420.toBgra(packed, 0, dstW, dstH, outBgra);

        // Verify left quadrant is red-dominant and right quadrant is blue-dominant
        int leftIdx = (360 * dstW + 200) * 4;
        int leftB = outBgra.get(leftIdx) & 0xFF;
        int leftR = outBgra.get(leftIdx + 2) & 0xFF;
        assertTrue(leftR > 190 && leftB < 70, "Expected red on left, got R=" + leftR + " B=" + leftB);

        int rightIdx = (360 * dstW + 1000) * 4;
        int rightB = outBgra.get(rightIdx) & 0xFF;
        int rightR = outBgra.get(rightIdx + 2) & 0xFF;
        assertTrue(rightB > 190 && rightR < 70, "Expected blue on right, got R=" + rightR + " B=" + rightB);

        // Verify zero-bounce toBgraInts matches toBgra byte layout (little-endian 0xFFRRGGBB)
        int[] outInts = StreamI420.toBgraInts(packed, 0, dstW, dstH, new int[dstW * dstH]);
        int leftPixel = outInts[360 * dstW + 200];
        assertEquals(leftB, leftPixel & 0xFF);
        assertEquals(outBgra.get(leftIdx + 1) & 0xFF, (leftPixel >>> 8) & 0xFF);
        assertEquals(leftR, (leftPixel >>> 16) & 0xFF);
        assertEquals(0xFF, (leftPixel >>> 24) & 0xFF);

        int rightPixel = outInts[360 * dstW + 1000];
        assertEquals(rightB, rightPixel & 0xFF);
        assertEquals(rightR, (rightPixel >>> 16) & 0xFF);
    }

    @Test
    void convertsDirtyRectFromLittleEndianBgra() {
        int w = 64, h = 64;
        ByteBuffer bgra = ByteBuffer.allocateDirect(w * h * 4);
        // Fill green background
        for (int i = 0; i < w * h; i++) {
            bgra.put((byte) 20).put((byte) 200).put((byte) 20).put((byte) 0xFF);
        }
        bgra.flip();
        StreamI420 i420 = new StreamI420(w, h);
        i420.updateFromBgra(bgra, null);

        // Paint red rectangle at (16, 16, 16, 16)
        for (int y = 16; y < 32; y++) {
            for (int x = 16; x < 32; x++) {
                int p = (y * w + x) * 4;
                bgra.put(p, (byte) 30).put(p + 1, (byte) 30).put(p + 2, (byte) 230).put(p + 3, (byte) 0xFF);
            }
        }
        i420.updateFromBgra(bgra, new java.awt.Rectangle[]{new java.awt.Rectangle(16, 16, 16, 16)});

        byte[] packed = new byte[StreamI420.byteCount(w, h)];
        i420.writeTo(ByteBuffer.wrap(packed));
        int[] argb = StreamI420.toBgraInts(packed, 0, w, h, new int[w * h]);

        int inside = argb[24 * w + 24];
        int outside = argb[4 * w + 4];
        assertTrue(((inside >>> 16) & 0xFF) > 190 && ((inside >>> 8) & 0xFF) < 70, "Inside rect should be red");
        assertTrue(((outside >>> 8) & 0xFF) > 160 && ((outside >>> 16) & 0xFF) < 70, "Outside rect should stay green");
    }
}
