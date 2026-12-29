package io.github.mnaputra.craftron.browser;

import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Double-buffered pixel bridge between CEF's off-screen paint thread and Minecraft's GPU texture pipeline.
 * <p>
 * The paint thread converts BGRA frames into GPU-ready {@code RGBA8_UNORM} inside the back buffer. The render
 * thread swaps buffers in O(1) and uploads from the front buffer without holding the lock, so neither thread
 * waits for the other's pixel work: if a frame is being converted right now, the upload simply happens on the
 * next game frame.
 */
public final class BrowserFrameBuffer {
    /** Returned by {@link #uploadRgba} while no frame has been painted yet. */
    public static final long NOT_UPLOADED = -1L;

    private final ReentrantLock lock = new ReentrantLock();
    private volatile long generation = 0L;
    private volatile int width;
    private volatile int height;
    private volatile ColorAdjustment colorAdjustment = ColorAdjustment.NEUTRAL;

    // Guarded by lock
    private Frame back = new Frame();
    private final DirtyRegion pending = new DirtyRegion(); // Changed since the last swap
    private ColorAdjustment paintedColors;
    private int[] rowScratch = new int[0];

    // Swapped under the lock, otherwise only touched by the render thread
    private Frame front = new Frame();
    private long frontGeneration = NOT_UPLOADED;
    private final DirtyRegion uploading = new DirtyRegion();
    private ByteBuffer packedScratch;

    /**
     * One of the two buffers. Memory only ever grows, so switching resolutions back and forth does not keep
     * allocating direct buffers (which are freed late, by the garbage collector).
     */
    private static final class Frame {
        private ByteBuffer bytes;
        private IntBuffer pixels;
        private int width;
        private int height;
        private ColorAdjustment colors;
        /** Where this buffer is behind the latest frame, because that was painted into the other one. */
        private final DirtyRegion stale = new DirtyRegion();

        private void resize(int newWidth, int newHeight) {
            int byteCount = newWidth * newHeight * 4;
            if (bytes == null || bytes.capacity() < byteCount) {
                bytes = ByteBuffer.allocateDirect(byteCount);
                pixels = bytes.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            }
            width = newWidth;
            height = newHeight;
            stale.setFull(newWidth, newHeight);
        }
    }

    public BrowserFrameBuffer(int initialWidth, int initialHeight) {
        this.width = Math.max(1, initialWidth);
        this.height = Math.max(1, initialHeight);
    }

    /**
     * Sets brightness and contrast for frames painted from now on; the next one is converted completely.
     *
     * @return whether an already painted frame is outdated now, so the browser should be asked to repaint
     */
    public boolean setColorAdjust(float brightness, float contrast) {
        ColorAdjustment adjustment = ColorAdjustment.of(brightness, contrast);
        if (adjustment.isCloseTo(colorAdjustment)) {
            return false;
        }
        colorAdjustment = adjustment;
        return generation > 0L;
    }

    /**
     * Full-frame convenience overload (delegates to dirty-rect path).
     */
    public void updateFromBgra(ByteBuffer bgraBuffer, int frameWidth, int frameHeight) {
        updateFromBgra(bgraBuffer, frameWidth, frameHeight, null);
    }

    /**
     * Converts a frame from CEF's {@code onPaint}. {@code bgraBuffer} must hold the whole frame;
     * {@code dirtyRects} tells which parts changed since the previous call ({@code null} or empty: everything).
     */
    public void updateFromBgra(ByteBuffer bgraBuffer, int frameWidth, int frameHeight, Rectangle[] dirtyRects) {
        if (bgraBuffer == null || frameWidth <= 0 || frameHeight <= 0
                || bgraBuffer.remaining() < frameWidth * frameHeight * 4) {
            return;
        }
        IntBuffer source = bgraBuffer.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        paint(source, frameWidth, frameHeight, dirtyRects, colorAdjustment);
    }

    /**
     * Replaces the buffer contents with precomputed ARGB pixels (0xAARRGGBB), used by procedural
     * standby and download-progress overlays.
     */
    public void updateFromArgb(int[] sourceArgb, int frameWidth, int frameHeight) {
        if (sourceArgb == null || frameWidth <= 0 || frameHeight <= 0 || sourceArgb.length < frameWidth * frameHeight) {
            return;
        }
        paint(IntBuffer.wrap(sourceArgb), frameWidth, frameHeight, null, ColorAdjustment.NEUTRAL);
    }

    /**
     * Replaces the buffer contents with packed little-endian BGRA pixels ({@code 0xFFRRGGBB}) while preserving
     * brightness and contrast adjustments (used by the Mode B viewer decoder to avoid an extra ByteBuffer copy).
     */
    public void updateFromBgraInts(int[] sourceBgra, int frameWidth, int frameHeight) {
        if (sourceBgra == null || frameWidth <= 0 || frameHeight <= 0 || sourceBgra.length < frameWidth * frameHeight) {
            return;
        }
        paint(IntBuffer.wrap(sourceBgra), frameWidth, frameHeight, null, colorAdjustment);
    }

    private void paint(IntBuffer source, int frameWidth, int frameHeight, Rectangle[] dirtyRects, ColorAdjustment colors) {
        lock.lock();
        try {
            Frame frame = back;
            if (frame.width != frameWidth || frame.height != frameHeight) {
                frame.resize(frameWidth, frameHeight);
            }
            if (generation == 0L || width != frameWidth || height != frameHeight || colors != paintedColors
                    || dirtyRects == null || dirtyRects.length == 0) {
                pending.setFull(frameWidth, frameHeight);
                frame.stale.setFull(frameWidth, frameHeight);
            } else {
                for (Rectangle r : dirtyRects) {
                    if (r != null) {
                        pending.add(r.x, r.y, r.width, r.height);
                        frame.stale.add(r.x, r.y, r.width, r.height);
                    }
                }
                if (frame.colors != colors) {
                    frame.stale.setFull(frameWidth, frameHeight);
                }
            }

            // The source holds the whole frame, so parts painted into the other buffer are caught up from it too
            frame.stale.forEach((x, y, w, h) -> convert(source, frame.pixels, frameWidth, x, y, w, h, colors));
            frame.stale.clear();
            frame.colors = colors;
            paintedColors = colors;
            width = frameWidth;
            height = frameHeight;
            generation++;
        } finally {
            lock.unlock();
        }
    }

    private void convert(IntBuffer source, IntBuffer target, int stride, int x, int y, int w, int h, ColorAdjustment colors) {
        if (rowScratch.length < w) {
            rowScratch = new int[w];
        }
        int[] row = rowScratch;
        for (int offset = y * stride + x, end = offset + h * stride; offset < end; offset += stride) {
            source.get(offset, row, 0, w);
            colors.convert(row, w);
            target.put(offset, row, 0, w);
        }
    }

    /**
     * Number of frames painted so far.
     */
    public long generation() {
        return generation;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /**
     * Hands the parts changed since the previous call to {@code uploader}, one call per rectangle. Never blocks
     * and must always be called from the same (render) thread.
     *
     * @param forceFullUpload true when the GPU texture does not hold this buffer's previous frame
     * @return generation the GPU texture now shows. Older than {@link #generation()} when the paint thread was
     *         busy (try again next game frame), or {@link #NOT_UPLOADED} when there is no frame at all
     */
    public long uploadRgba(boolean forceFullUpload, RgbaUploader uploader) {
        if (lock.tryLock()) {
            try {
                if (!pending.isEmpty()) {
                    Frame painted = back;
                    back = front;
                    front = painted;
                    uploading.copyFrom(pending);
                    pending.clear();
                    // Lacks exactly what was painted into the other buffer; a resize marks everything stale anyway
                    if (back.width == painted.width && back.height == painted.height) {
                        uploading.forEach(back.stale::add);
                    }
                }
                if (generation > 0L) {
                    frontGeneration = generation;
                }
            } finally {
                lock.unlock();
            }
        }

        if (frontGeneration == NOT_UPLOADED) {
            return NOT_UPLOADED;
        }
        if (forceFullUpload) {
            uploading.setFull(front.width, front.height);
        }
        uploading.forEach((x, y, w, h) -> uploader.upload(front.width, front.height, x, y, w, h, packed(x, y, w, h)));
        uploading.clear();
        return frontGeneration;
    }

    /**
     * Tightly packed pixels of a front buffer rectangle; full-width rectangles need no copy.
     */
    private ByteBuffer packed(int x, int y, int w, int h) {
        int stride = front.width * 4;
        int rowBytes = w * 4;
        int start = y * stride + x * 4;
        if (rowBytes == stride) {
            return front.bytes.slice(start, h * stride);
        }
        int byteCount = rowBytes * h;
        if (packedScratch == null || packedScratch.capacity() < byteCount) {
            packedScratch = ByteBuffer.allocateDirect(byteCount);
        }
        for (int row = 0; row < h; row++) {
            packedScratch.put(row * rowBytes, front.bytes, start + row * stride, rowBytes);
        }
        return packedScratch.slice(0, byteCount);
    }

    /**
     * Convenience ARGB snapshot reader (used for screenshots & unit tests).
     */
    public long readSnapshot(FrameConsumer consumer) {
        lock.lock();
        try {
            int[] argb = new int[width * height];
            if (generation > 0L) {
                Frame latest = pending.isEmpty() ? front : back;
                latest.pixels.get(0, argb);
                for (int i = 0; i < argb.length; i++) {
                    int p = argb[i];
                    argb[i] = (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16);
                }
            }
            consumer.accept(width, height, argb);
            return generation;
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
