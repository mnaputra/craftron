package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrowserFrameBufferTest {

    @Test
    void convertsBgraToArgbAndIncrementsGeneration() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(2, 1);
        assertEquals(0L, fb.generation());

        // Pixel 0: B=0x11, G=0x22, R=0x33, A=0xFF -> ARGB 0xFF332211
        // Pixel 1: B=0xAA, G=0xBB, R=0xCC, A=0x00 -> alpha forced opaque -> 0xFFCCBBAA
        ByteBuffer bgra = ByteBuffer.allocateDirect(8);
        bgra.put((byte) 0x11).put((byte) 0x22).put((byte) 0x33).put((byte) 0xFF);
        bgra.put((byte) 0xAA).put((byte) 0xBB).put((byte) 0xCC).put((byte) 0x00);
        bgra.flip();

        fb.updateFromBgra(bgra, 2, 1);
        assertEquals(1L, fb.generation());

        fb.readSnapshot((w, h, pixels) -> {
            assertEquals(2, w);
            assertEquals(1, h);
            assertEquals(0xFF332211, pixels[0]);
            assertEquals(0xFFCCBBAA, pixels[1]);
        });
    }

    @Test
    void rendersStandbyAndDownloadingPatterns() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(128, 64);
        TestPatternRenderer.renderStatusFrame(fb, 128, 64, BrowserStatus.DOWNLOADING, 0.5f, true);
        assertEquals(1L, fb.generation());
        assertEquals(128, fb.width());
        assertEquals(64, fb.height());

        TestPatternRenderer.renderStatusFrame(fb, 128, 64, BrowserStatus.READY, 1.0f, false);
        assertEquals(2L, fb.generation());
        assertTrue(fb.width() == 128);
    }
}
