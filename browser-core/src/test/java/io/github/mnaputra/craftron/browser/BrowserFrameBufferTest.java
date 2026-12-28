package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.Test;

import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrowserFrameBufferTest {

    @Test
    void convertsBgraToRgbaAndUploadsFullFrame() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(2, 1);
        assertEquals(0L, fb.generation());

        // Pixel 0: B=0x11, G=0x22, R=0x33, A=0xFF -> RGBA (0x33, 0x22, 0x11, 0xFF)
        // Pixel 1: B=0xAA, G=0xBB, R=0xCC, A=0x00 -> alpha forced 0xFF
        ByteBuffer bgra = ByteBuffer.allocateDirect(8);
        bgra.put((byte) 0x11).put((byte) 0x22).put((byte) 0x33).put((byte) 0xFF);
        bgra.put((byte) 0xAA).put((byte) 0xBB).put((byte) 0xCC).put((byte) 0x00);
        bgra.flip();

        fb.updateFromBgra(bgra, 2, 1);
        assertEquals(1L, fb.generation());

        fb.uploadRgba(false, (w, h, dx, dy, rw, rh, bytes) -> {
            assertEquals(2, w);
            assertEquals(1, h);
            assertEquals(0, dx);
            assertEquals(0, dy);
            assertEquals(2, rw);
            assertEquals(1, rh);
            assertEquals((byte) 0x33, bytes.get(0));
            assertEquals((byte) 0x22, bytes.get(1));
            assertEquals((byte) 0x11, bytes.get(2));
            assertEquals((byte) 0xFF, bytes.get(3));
            assertEquals((byte) 0xFF, bytes.get(7));
        });
    }

    @Test
    void uploadsOnlyDirtySubRectangleOnIncrementalPaint() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(4, 4);
        ByteBuffer bgra = ByteBuffer.allocateDirect(4 * 4 * 4);
        fb.updateFromBgra(bgra, 4, 4);
        fb.uploadRgba(true, (w, h, dx, dy, rw, rh, bytes) -> {});

        // Dirty update only for 1x1 pixel at (2, 3)
        int off = (3 * 4 + 2) * 4;
        bgra.put(off, (byte) 0x10);
        bgra.put(off + 1, (byte) 0x20);
        bgra.put(off + 2, (byte) 0xF0);
        bgra.put(off + 3, (byte) 0xFF);

        fb.updateFromBgra(bgra, 4, 4, new Rectangle[]{new Rectangle(2, 3, 1, 1)});

        AtomicInteger uploadedW = new AtomicInteger();
        AtomicInteger uploadedH = new AtomicInteger();
        fb.uploadRgba(false, (w, h, dx, dy, rw, rh, bytes) -> {
            assertEquals(2, dx);
            assertEquals(3, dy);
            uploadedW.set(rw);
            uploadedH.set(rh);
            assertEquals(4, bytes.remaining());
            assertEquals((byte) 0xF0, bytes.get(0));
        });
        assertEquals(1, uploadedW.get());
        assertEquals(1, uploadedH.get());
    }

    @Test
    void brightnessLutBoostsPixelValuesImmediately() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(1, 1);
        ByteBuffer bgra = ByteBuffer.allocateDirect(4);
        bgra.put((byte) 100).put((byte) 100).put((byte) 100).put((byte) 0xFF);
        bgra.flip();

        fb.updateFromBgra(bgra, 1, 1);
        fb.setColorAdjust(1.30f, 1.15f);

        fb.readSnapshot((w, h, pixels) -> {
            int r = (pixels[0] >>> 16) & 0xFF;
            assertTrue(r > 100, "Boosted red channel should exceed 100, got " + r);
        });
    }

    @Test
    void mapsCommonGlfwKeysToAwt() {
        assertEquals(KeyEvent.VK_ENTER, GlfwToAwtKeyMapper.toAwtKeyCode(257));
        assertEquals(KeyEvent.VK_BACK_SPACE, GlfwToAwtKeyMapper.toAwtKeyCode(259));
        assertEquals(KeyEvent.VK_A, GlfwToAwtKeyMapper.toAwtKeyCode('A'));
    }

    @Test
    void rendersStandbyAndDownloadingPatterns() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(128, 64);
        TestPatternRenderer.renderStatusFrame(fb, 128, 64, BrowserStatus.DOWNLOADING, 0.5f, true);
        assertEquals(1L, fb.generation());
        assertEquals(128, fb.width());
        assertEquals(64, fb.height());
    }
}
