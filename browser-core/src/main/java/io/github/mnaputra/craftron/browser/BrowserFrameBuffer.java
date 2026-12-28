package io.github.mnaputra.craftron.browser;

import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * High-performance thread-safe pixel buffer bridging CEF's off-screen paint thread and Minecraft's
 * GPU texture pipeline.
 * <p>
 * Converts CEF's BGRA frames directly into GPU-ready {@code RGBA8_UNORM} inside a direct
 * {@link ByteBuffer} on CEF's background paint thread using a precomputed 256-entry brightness/contrast
 * LUT and CEF dirty rectangles, so the Minecraft render thread performs zero per-pixel loops.
 */
public final class BrowserFrameBuffer {
    private final ReentrantLock lock = new ReentrantLock();
    private final AtomicLong generation = new AtomicLong(0L);

    private int width;
    private int height;
    private ByteBuffer rgbaDirect;
    private ByteBuffer dirtyScratch;

    // Raw unmodified BGRA cache so brightness/contrast adjustments apply instantly without waiting for CEF repaint
    private byte[] rawBgraCache;
    private byte[] colorLut = buildColorLut(1.0f, 1.0f);
    private float brightness = 1.0f;
    private float contrast = 1.0f;

    // Accumulated dirty region awaiting GPU upload
    private boolean fullDirty = true;
    private boolean hasDirty = false;
    private int dirtyMinX, dirtyMinY, dirtyMaxX, dirtyMaxY;

    public BrowserFrameBuffer(int initialWidth, int initialHeight) {
        this.width = Math.max(1, initialWidth);
        this.height = Math.max(1, initialHeight);
        this.rgbaDirect = ByteBuffer.allocateDirect(this.width * this.height * 4);
        this.rawBgraCache = new byte[this.width * this.height * 4];
    }

    public static byte[] buildColorLut(float brightness, float contrast) {
        float b = Math.max(0.25f, Math.min(1.75f, brightness));
        float c = Math.max(0.50f, Math.min(1.75f, contrast));
        byte[] lut = new byte[256];
        for (int i = 0; i < 256; i++) {
            float v = ((i / 255.0f) - 0.5f) * c + 0.5f;
            v = v * b;
            int out = Math.round(v * 255.0f);
            if (out < 0) out = 0;
            else if (out > 255) out = 255;
            lut[i] = (byte) out;
        }
        return lut;
    }

    /**
     * Adjusts display brightness and contrast immediately using a fast 256-entry LUT.
     */
    public void setColorAdjust(float newBrightness, float newContrast) {
        float clampedB = Math.max(0.25f, Math.min(1.75f, newBrightness));
        float clampedC = Math.max(0.50f, Math.min(1.75f, newContrast));
        lock.lock();
        try {
            if (Math.abs(this.brightness - clampedB) < 0.005f && Math.abs(this.contrast - clampedC) < 0.005f) {
                return;
            }
            this.brightness = clampedB;
            this.contrast = clampedC;
            this.colorLut = buildColorLut(clampedB, clampedC);
            if (generation.get() > 0L) {
                reapplyLutFromRawCache();
                markFullDirty();
                generation.incrementAndGet();
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Full-frame convenience overload (delegates to dirty-rect path).
     */
    public void updateFromBgra(ByteBuffer bgraBuffer, int frameWidth, int frameHeight) {
        updateFromBgra(bgraBuffer, frameWidth, frameHeight, null);
    }

    /**
     * Copies updated pixels from CEF's BGRA {@code onPaint} buffer directly into the GPU-ready RGBA
     * direct buffer, restricting conversion work to {@code dirtyRects} when dimensions are unchanged.
     */
    public void updateFromBgra(ByteBuffer bgraBuffer, int frameWidth, int frameHeight, Rectangle[] dirtyRects) {
        if (bgraBuffer == null || frameWidth <= 0 || frameHeight <= 0) {
            return;
        }
        int byteCount = frameWidth * frameHeight * 4;
        if (bgraBuffer.remaining() < byteCount) {
            return;
        }

        lock.lock();
        try {
            boolean resized = (this.width != frameWidth || this.height != frameHeight
                    || this.rgbaDirect == null || this.rgbaDirect.capacity() != byteCount);
            if (resized) {
                this.width = frameWidth;
                this.height = frameHeight;
                this.rgbaDirect = ByteBuffer.allocateDirect(byteCount);
                this.rawBgraCache = new byte[byteCount];
                markFullDirty();
            }

            int basePos = bgraBuffer.position();
            byte[] lut = this.colorLut;

            // Decide whether to update only dirty rects or the full frame
            boolean useDirty = !resized && generation.get() > 0L && dirtyRects != null && dirtyRects.length > 0;
            if (useDirty) {
                int dirtyPixels = 0;
                for (Rectangle r : dirtyRects) {
                    if (r != null && r.width > 0 && r.height > 0) {
                        dirtyPixels += r.width * r.height;
                    }
                }
                // If dirty rects cover >65% of the screen, a single linear pass is faster
                if (dirtyPixels > (frameWidth * frameHeight * 65) / 100) {
                    useDirty = false;
                }
            }

            if (!useDirty) {
                convertRegion(bgraBuffer, basePos, 0, 0, frameWidth, frameHeight, frameWidth, lut);
                markFullDirty();
            } else {
                for (Rectangle r : dirtyRects) {
                    if (r == null || r.width <= 0 || r.height <= 0) {
                        continue;
                    }
                    int rx = Math.max(0, Math.min(frameWidth, r.x));
                    int ry = Math.max(0, Math.min(frameHeight, r.y));
                    int rw = Math.max(0, Math.min(frameWidth - rx, r.width));
                    int rh = Math.max(0, Math.min(frameHeight - ry, r.height));
                    if (rw == 0 || rh == 0) {
                        continue;
                    }
                    convertRegion(bgraBuffer, basePos, rx, ry, rw, rh, frameWidth, lut);
                    expandDirty(rx, ry, rx + rw, ry + rh);
                }
            }

            generation.incrementAndGet();
        } finally {
            lock.unlock();
        }
    }

    private void convertRegion(
            ByteBuffer bgraBuffer,
            int basePos,
            int rx,
            int ry,
            int rw,
            int rh,
            int stridePixels,
            byte[] lut
    ) {
        ByteBuffer dst = this.rgbaDirect;
        byte[] raw = this.rawBgraCache;
        for (int y = ry; y < ry + rh; y++) {
            int rowStart = (y * stridePixels + rx) << 2;
            int rowEnd = rowStart + (rw << 2);
            for (int off = rowStart; off < rowEnd; off += 4) {
                int srcOff = basePos + off;
                byte b = bgraBuffer.get(srcOff);
                byte g = bgraBuffer.get(srcOff + 1);
                byte r = bgraBuffer.get(srcOff + 2);
                byte a = bgraBuffer.get(srcOff + 3);
                raw[off] = b;
                raw[off + 1] = g;
                raw[off + 2] = r;
                raw[off + 3] = a;

                dst.put(off, lut[r & 0xFF]);
                dst.put(off + 1, lut[g & 0xFF]);
                dst.put(off + 2, lut[b & 0xFF]);
                dst.put(off + 3, a == 0 ? (byte) 0xFF : a);
            }
        }
    }

    private void reapplyLutFromRawCache() {
        byte[] raw = this.rawBgraCache;
        byte[] lut = this.colorLut;
        ByteBuffer dst = this.rgbaDirect;
        int len = this.width * this.height * 4;
        for (int off = 0; off < len; off += 4) {
            byte b = raw[off];
            byte g = raw[off + 1];
            byte r = raw[off + 2];
            byte a = raw[off + 3];
            dst.put(off, lut[r & 0xFF]);
            dst.put(off + 1, lut[g & 0xFF]);
            dst.put(off + 2, lut[b & 0xFF]);
            dst.put(off + 3, a == 0 ? (byte) 0xFF : a);
        }
    }

    /**
     * Replaces the buffer contents with precomputed ARGB pixels (0xAARRGGBB), used by procedural
     * standby and download-progress overlays.
     */
    public void updateFromArgb(int[] sourceArgb, int frameWidth, int frameHeight) {
        if (sourceArgb == null || frameWidth <= 0 || frameHeight <= 0) {
            return;
        }
        int pixelCount = frameWidth * frameHeight;
        if (sourceArgb.length < pixelCount) {
            return;
        }
        lock.lock();
        try {
            int byteCount = pixelCount * 4;
            if (this.width != frameWidth || this.height != frameHeight
                    || this.rgbaDirect == null || this.rgbaDirect.capacity() != byteCount) {
                this.width = frameWidth;
                this.height = frameHeight;
                this.rgbaDirect = ByteBuffer.allocateDirect(byteCount);
                this.rawBgraCache = new byte[byteCount];
            }
            ByteBuffer dst = this.rgbaDirect;
            for (int i = 0; i < pixelCount; i++) {
                int argb = sourceArgb[i];
                int off = i << 2;
                byte r = (byte) ((argb >>> 16) & 0xFF);
                byte g = (byte) ((argb >>> 8) & 0xFF);
                byte b = (byte) (argb & 0xFF);
                byte a = (byte) ((argb >>> 24) & 0xFF);
                dst.put(off, r);
                dst.put(off + 1, g);
                dst.put(off + 2, b);
                dst.put(off + 3, a);
                rawBgraCache[off] = b;
                rawBgraCache[off + 1] = g;
                rawBgraCache[off + 2] = r;
                rawBgraCache[off + 3] = a;
            }
            markFullDirty();
            generation.incrementAndGet();
        } finally {
            lock.unlock();
        }
    }

    private void markFullDirty() {
        this.fullDirty = true;
        this.hasDirty = true;
        this.dirtyMinX = 0;
        this.dirtyMinY = 0;
        this.dirtyMaxX = this.width;
        this.dirtyMaxY = this.height;
    }

    private void expandDirty(int x0, int y0, int x1, int y1) {
        if (!hasDirty) {
            hasDirty = true;
            fullDirty = false;
            dirtyMinX = x0;
            dirtyMinY = y0;
            dirtyMaxX = x1;
            dirtyMaxY = y1;
        } else if (!fullDirty) {
            if (x0 < dirtyMinX) dirtyMinX = x0;
            if (y0 < dirtyMinY) dirtyMinY = y0;
            if (x1 > dirtyMaxX) dirtyMaxX = x1;
            if (y1 > dirtyMaxY) dirtyMaxY = y1;
        }
    }

    public long generation() {
        return generation.get();
    }

    public int width() {
        lock.lock();
        try {
            return width;
        } finally {
            lock.unlock();
        }
    }

    public int height() {
        lock.lock();
        try {
            return height;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Zero-per-pixel-loop GPU upload path for Minecraft's render thread.
     * Supplies either the full RGBA direct buffer or a tightly-packed dirty sub-rectangle direct buffer.
     *
     * @param forceFullUpload true when the GPU texture was newly created or resized
     */
    public long uploadRgba(boolean forceFullUpload, RgbaUploader uploader) {
        lock.lock();
        try {
            long gen = generation.get();
            int w = this.width;
            int h = this.height;
            if (forceFullUpload || fullDirty || !hasDirty) {
                ByteBuffer view = rgbaDirect.duplicate();
                view.position(0).limit(w * h * 4);
                uploader.upload(w, h, 0, 0, w, h, view);
            } else {
                int x0 = Math.max(0, Math.min(w, dirtyMinX));
                int y0 = Math.max(0, Math.min(h, dirtyMinY));
                int rw = Math.max(1, Math.min(w - x0, dirtyMaxX - x0));
                int rh = Math.max(1, Math.min(h - y0, dirtyMaxY - y0));

                if (x0 == 0 && rw == w) {
                    // Contiguous row slice — zero copy!
                    int startByte = (y0 * w) << 2;
                    int lenBytes = (rh * w) << 2;
                    ByteBuffer view = rgbaDirect.duplicate();
                    view.position(startByte).limit(startByte + lenBytes);
                    uploader.upload(w, h, 0, y0, w, rh, view);
                } else {
                    int needed = rw * rh * 4;
                    if (dirtyScratch == null || dirtyScratch.capacity() < needed) {
                        dirtyScratch = ByteBuffer.allocateDirect(needed);
                    }
                    dirtyScratch.clear();
                    int rowBytes = rw << 2;
                    ByteBuffer src = rgbaDirect.duplicate();
                    for (int row = 0; row < rh; row++) {
                        int srcPos = ((y0 + row) * w + x0) << 2;
                        src.limit(srcPos + rowBytes).position(srcPos);
                        dirtyScratch.put(src);
                    }
                    dirtyScratch.flip();
                    uploader.upload(w, h, x0, y0, rw, rh, dirtyScratch);
                }
            }
            fullDirty = false;
            hasDirty = false;
            return gen;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Convenience ARGB snapshot reader (used for screenshots & unit tests).
     */
    public long readSnapshot(FrameConsumer consumer) {
        lock.lock();
        try {
            long gen = generation.get();
            int pixelCount = width * height;
            int[] argb = new int[pixelCount];
            for (int i = 0; i < pixelCount; i++) {
                int off = i << 2;
                int r = rgbaDirect.get(off) & 0xFF;
                int g = rgbaDirect.get(off + 1) & 0xFF;
                int b = rgbaDirect.get(off + 2) & 0xFF;
                int a = rgbaDirect.get(off + 3) & 0xFF;
                argb[i] = (a << 24) | (r << 16) | (g << 8) | b;
            }
            consumer.accept(width, height, argb);
            return gen;
        } finally {
            lock.unlock();
        }
    }

    @FunctionalInterface
    public interface RgbaUploader {
        void upload(int textureWidth, int textureHeight, int destX, int destY, int rectW, int rectH, ByteBuffer rgbaBytes);
    }

    @FunctionalInterface
    public interface FrameConsumer {
        void accept(int width, int height, int[] argbPixels);
    }
}
