package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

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
    void colorAdjustConvertsWholeFrameOnNextPaint() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(4, 4);
        ByteBuffer bgra = solidFrame(4, 4, 0xFF646464);
        assertFalse(fb.setColorAdjust(1.20f, 1.0f), "nothing painted yet, so no repaint needed");
        fb.setColorAdjust(1.0f, 1.0f);

        fb.updateFromBgra(bgra, 4, 4);
        assertPixels(fb, (x, y) -> 0xFF646464);

        assertTrue(fb.setColorAdjust(1.30f, 1.0f));
        assertFalse(fb.setColorAdjust(1.30f, 1.0f), "unchanged");
        // Even a paint reporting a single changed pixel must not leave the rest in the old brightness
        fb.updateFromBgra(bgra, 4, 4, new Rectangle[]{new Rectangle(0, 0, 1, 1)});
        assertPixels(fb, (x, y) -> 0xFF828282);

        fb.setColorAdjust(1.0f, 1.0f);
        fb.updateFromBgra(bgra, 4, 4, new Rectangle[]{new Rectangle(0, 0, 1, 1)});
        assertPixels(fb, (x, y) -> 0xFF646464);
    }

    @Test
    void separateCornersAreUploadedSeparately() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(1920, 1080);
        ByteBuffer bgra = solidFrame(1920, 1080, 0xFF000000);
        fb.updateFromBgra(bgra, 1920, 1080);
        fb.uploadRgba(true, (w, h, dx, dy, rw, rh, bytes) -> {});

        fb.updateFromBgra(bgra, 1920, 1080, new Rectangle[]{
                new Rectangle(0, 0, 32, 32), new Rectangle(1888, 1048, 32, 32)});
        List<Rectangle> uploads = new ArrayList<>();
        fb.uploadRgba(false, (w, h, dx, dy, rw, rh, bytes) -> {
            assertEquals(rw * rh * 4, bytes.remaining());
            uploads.add(new Rectangle(dx, dy, rw, rh));
        });
        assertEquals(Set.of(new Rectangle(0, 0, 32, 32), new Rectangle(1888, 1048, 32, 32)), Set.copyOf(uploads));
    }

    @Test
    void nothingIsUploadedBeforeTheFirstPaint() {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(4, 4);
        assertEquals(BrowserFrameBuffer.NOT_UPLOADED, fb.uploadRgba(true, (w, h, dx, dy, rw, rh, bytes) -> fail()));
    }

    /**
     * Paints random rectangles, resizes and brightness changes, uploading only now and then. A simulated GPU
     * texture must always end up identical to the page, although every paint reaches only one of the two buffers.
     */
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5})
    void textureAlwaysMatchesThePage(long seed) {
        Random random = new Random(seed);
        BrowserFrameBuffer fb = new BrowserFrameBuffer(1, 1);
        FakeTexture texture = new FakeTexture();
        int width = 0;
        int height = 0;
        int[] page = {};
        boolean boosted = false;
        for (int step = 0; step < 2000; step++) {
            Rectangle[] dirty = null;
            if (step == 0 || random.nextInt(40) == 0) {
                width = 1 + random.nextInt(24);
                height = 1 + random.nextInt(24);
                page = random.ints(width * height).map(p -> p | 0xFF000000).toArray();
            } else {
                dirty = new Rectangle[1 + random.nextInt(12)];
                for (int i = 0; i < dirty.length; i++) {
                    int x = random.nextInt(width);
                    int y = random.nextInt(height);
                    dirty[i] = new Rectangle(x, y, 1 + random.nextInt(width - x), 1 + random.nextInt(height - y));
                    if (random.nextInt(4) > 0) {
                        dirty[i].setSize(1, 1);
                    }
                    for (int py = y; py < y + dirty[i].height; py++) {
                        for (int px = x; px < x + dirty[i].width; px++) {
                            page[py * width + px] = random.nextInt() | 0xFF000000;
                        }
                    }
                }
            }
            if (random.nextInt(60) == 0) {
                boosted = !boosted;
                fb.setColorAdjust(boosted ? 1.32f : 1.0f, boosted ? 1.20f : 1.0f);
            }
            fb.updateFromBgra(toBgra(page), width, height, dirty);

            if (random.nextInt(3) == 0) {
                assertEquals(fb.generation(), fb.uploadRgba(false, texture));
                int[] expected = page.clone();
                ColorAdjustment.of(boosted ? 1.32f : 1.0f, boosted ? 1.20f : 1.0f).convert(expected, expected.length);
                assertArrayEquals(expected, texture.pixels, "step " + step);
            }
        }
    }

    @Test
    void uploadNeverWaitsForAnOngoingPaint() throws Exception {
        BrowserFrameBuffer fb = new BrowserFrameBuffer(4, 4);
        fb.updateFromBgra(solidFrame(4, 4, 0xFF112233), 4, 4);
        FakeTexture texture = new FakeTexture();
        assertEquals(1L, fb.uploadRgba(true, texture));

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // A snapshot holds the same lock as a paint, and lets the test decide for how long
        Thread painter = Thread.ofPlatform().start(() -> fb.readSnapshot((w, h, pixels) -> {
            locked.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        locked.await();
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                assertEquals(1L, fb.uploadRgba(false, (w, h, dx, dy, rw, rh, bytes) -> fail("nothing new")));
                texture.pixels = null;
                assertEquals(1L, fb.uploadRgba(true, texture), "a new texture gets the previous frame");
                assertEquals(0xFF332211, texture.pixels[0]);
                assertTrue(fb.setColorAdjust(1.2f, 1.0f));
                assertEquals(4, fb.width());
            });
        } finally {
            release.countDown();
            painter.join();
        }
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

    /** GPU texture stand-in; holds RGBA bytes as little-endian ints. */
    private static final class FakeTexture implements BrowserFrameBuffer.RgbaUploader {
        private int[] pixels;

        @Override
        public void upload(int width, int height, int destX, int destY, int rectW, int rectH, ByteBuffer rgba) {
            if (pixels == null || pixels.length != width * height || (rectW == width && rectH == height)) {
                assertTrue(rectW == width && rectH == height, "a new texture needs a full upload");
                pixels = new int[width * height];
            }
            IntBuffer source = rgba.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            assertEquals(rectW * rectH, source.remaining());
            for (int row = 0; row < rectH; row++) {
                source.get(pixels, (destY + row) * width + destX, rectW);
            }
        }
    }

    private static ByteBuffer toBgra(int[] argb) {
        ByteBuffer buffer = ByteBuffer.allocateDirect(argb.length * 4);
        buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(argb);
        return buffer.order(ByteOrder.BIG_ENDIAN);
    }

    private static ByteBuffer solidFrame(int width, int height, int argb) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, argb);
        return toBgra(pixels);
    }

    private static void assertPixels(BrowserFrameBuffer fb, IntBinaryOperator expected) {
        fb.readSnapshot((w, h, pixels) -> {
            for (int i = 0; i < pixels.length; i++) {
                assertEquals(Integer.toHexString(expected.applyAsInt(i % w, i / w)), Integer.toHexString(pixels[i]));
            }
        });
    }
}
