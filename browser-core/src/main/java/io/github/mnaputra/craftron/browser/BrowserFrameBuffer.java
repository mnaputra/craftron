package io.github.mnaputra.craftron.browser;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe pixel buffer bridging CEF's off-screen paint thread and Minecraft's render thread.
 * Stores pixels as packed ARGB ints (0xAARRGGBB) which can be uploaded directly to Minecraft's
 * {@code NativeImage.setPixel(x, y, argb)} without intermediate allocations per frame.
 */
public final class BrowserFrameBuffer {
    private final ReentrantLock lock = new ReentrantLock();
    private final AtomicLong generation = new AtomicLong(0L);

    private int width;
    private int height;
    private int[] argbPixels;

    public BrowserFrameBuffer(int initialWidth, int initialHeight) {
        this.width = Math.max(1, initialWidth);
        this.height = Math.max(1, initialHeight);
        this.argbPixels = new int[this.width * this.height];
    }

    /**
     * Copies a full BGRA frame from CEF's {@code onPaint} callback into the internal ARGB buffer.
     */
    public void updateFromBgra(ByteBuffer bgraBuffer, int frameWidth, int frameHeight) {
        if (bgraBuffer == null || frameWidth <= 0 || frameHeight <= 0) {
            return;
        }
        int pixelCount = frameWidth * frameHeight;
        if (bgraBuffer.remaining() < pixelCount * 4) {
            return;
        }

        lock.lock();
        try {
            if (this.width != frameWidth || this.height != frameHeight || this.argbPixels.length != pixelCount) {
                this.width = frameWidth;
                this.height = frameHeight;
                this.argbPixels = new int[pixelCount];
            }

            int pos = bgraBuffer.position();
            for (int i = 0; i < pixelCount; i++) {
                int offset = pos + (i << 2);
                int b = bgraBuffer.get(offset) & 0xFF;
                int g = bgraBuffer.get(offset + 1) & 0xFF;
                int r = bgraBuffer.get(offset + 2) & 0xFF;
                int a = bgraBuffer.get(offset + 3) & 0xFF;
                // Force opaque alpha for LED screen surface unless explicitly transparent
                if (a == 0) {
                    a = 0xFF;
                }
                this.argbPixels[i] = (a << 24) | (r << 16) | (g << 8) | b;
            }
            generation.incrementAndGet();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Replaces the buffer contents with precomputed ARGB pixels (used by standby/status overlays).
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
            if (this.width != frameWidth || this.height != frameHeight || this.argbPixels.length != pixelCount) {
                this.width = frameWidth;
                this.height = frameHeight;
                this.argbPixels = new int[pixelCount];
            }
            System.arraycopy(sourceArgb, 0, this.argbPixels, 0, pixelCount);
            generation.incrementAndGet();
        } finally {
            lock.unlock();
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
     * Safely visits the current frame buffer while holding the lock so the caller can upload to GPU.
     */
    public long readSnapshot(FrameConsumer consumer) {
        lock.lock();
        try {
            long gen = generation.get();
            consumer.accept(width, height, argbPixels);
            return gen;
        } finally {
            lock.unlock();
        }
    }

    @FunctionalInterface
    public interface FrameConsumer {
        void accept(int width, int height, int[] argbPixels);
    }
}
