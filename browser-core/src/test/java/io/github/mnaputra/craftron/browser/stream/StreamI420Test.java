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
    }
}
