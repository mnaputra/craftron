package io.github.mnaputra.craftron.browser.stream;

import java.awt.Rectangle;
import java.nio.ByteBuffer;

/**
 * Converts between Chromium's {@code BGRA} paint buffers and planar {@code I420} (BT.601 limited range) for
 * low-bandwidth local WebSocket transfer to/from the hidden WebCodecs encoder/decoder pages.
 */
public final class StreamI420 {
    private final int width;
    private final int height;
    private final int chromaWidth;
    private final int chromaHeight;
    private final byte[] yPlane;
    private final byte[] uPlane;
    private final byte[] vPlane;
    private int cachedSrcWidth = -1;
    private int[] cachedXMap;

    public StreamI420(int width, int height) {
        this.width = width;
        this.height = height;
        this.chromaWidth = (width + 1) >> 1;
        this.chromaHeight = (height + 1) >> 1;
        this.yPlane = new byte[width * height];
        this.uPlane = new byte[chromaWidth * chromaHeight];
        this.vPlane = new byte[chromaWidth * chromaHeight];
    }

    public static int byteCount(int width, int height) {
        int cw = (width + 1) >> 1;
        int ch = (height + 1) >> 1;
        return width * height + 2 * cw * ch;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public void updateFromBgra(ByteBuffer bgra, Rectangle[] dirtyRects) {
        if (dirtyRects == null || dirtyRects.length == 0) {
            convertRect(bgra, 0, 0, width, height);
            return;
        }
        for (Rectangle r : dirtyRects) {
            if (r != null && r.width > 0 && r.height > 0) {
                int x0 = Math.max(0, r.x) & ~1;
                int y0 = Math.max(0, r.y) & ~1;
                int x1 = Math.min(width, (r.x + r.width + 1) & ~1);
                int y1 = Math.min(height, (r.y + r.height + 1) & ~1);
                convertRect(bgra, x0, y0, x1, y1);
            }
        }
    }

    /**
     * Converts a BGRA frame of arbitrary {@code srcWidth x srcHeight} (e.g. Windows HiDPI 125%/150% scaled paints)
     * into this buffer's {@code width x height} I420 layout without dropping frames.
     */
    public void updateFromBgraScaled(ByteBuffer bgra, int srcWidth, int srcHeight) {
        if (srcWidth <= 0 || srcHeight <= 0 || bgra.remaining() < srcWidth * srcHeight * 4) {
            return;
        }
        if (srcWidth == width && srcHeight == height) {
            convertRect(bgra, 0, 0, width, height);
            return;
        }
        if (cachedSrcWidth != srcWidth || cachedXMap == null) {
            int[] map = new int[width];
            for (int x = 0; x < width; x++) {
                map[x] = (int) (((long) x * srcWidth) / width) * 4;
            }
            cachedXMap = map;
            cachedSrcWidth = srcWidth;
        }
        int[] xMap = cachedXMap;
        int basePos = bgra.position();
        int srcStride = srcWidth * 4;
        for (int y = 0; y < height; y += 2) {
            int yNext = Math.min(y + 1, height - 1);
            int sy0 = (int) (((long) y * srcHeight) / height);
            int sy1 = (int) (((long) yNext * srcHeight) / height);
            int srcRow0 = basePos + sy0 * srcStride;
            int srcRow1 = basePos + sy1 * srcStride;
            int row0 = y * width;
            int row1 = yNext * width;
            int chromaRow = (y >> 1) * chromaWidth;
            for (int x = 0; x < width; x += 2) {
                int xNext = Math.min(x + 1, width - 1);
                int sx0 = xMap[x];
                int sx1 = xMap[xNext];
                int p00 = srcRow0 + sx0;
                int p01 = srcRow0 + sx1;
                int p10 = srcRow1 + sx0;
                int p11 = srcRow1 + sx1;

                int b00 = bgra.get(p00) & 0xFF, g00 = bgra.get(p00 + 1) & 0xFF, r00 = bgra.get(p00 + 2) & 0xFF;
                int b01 = bgra.get(p01) & 0xFF, g01 = bgra.get(p01 + 1) & 0xFF, r01 = bgra.get(p01 + 2) & 0xFF;
                int b10 = bgra.get(p10) & 0xFF, g10 = bgra.get(p10 + 1) & 0xFF, r10 = bgra.get(p10 + 2) & 0xFF;
                int b11 = bgra.get(p11) & 0xFF, g11 = bgra.get(p11 + 1) & 0xFF, r11 = bgra.get(p11 + 2) & 0xFF;

                yPlane[row0 + x] = (byte) (((66 * r00 + 129 * g00 + 25 * b00 + 128) >> 8) + 16);
                yPlane[row0 + xNext] = (byte) (((66 * r01 + 129 * g01 + 25 * b01 + 128) >> 8) + 16);
                yPlane[row1 + x] = (byte) (((66 * r10 + 129 * g10 + 25 * b10 + 128) >> 8) + 16);
                yPlane[row1 + xNext] = (byte) (((66 * r11 + 129 * g11 + 25 * b11 + 128) >> 8) + 16);

                int r = (r00 + r01 + r10 + r11 + 2) >> 2;
                int g = (g00 + g01 + g10 + g11 + 2) >> 2;
                int b = (b00 + b01 + b10 + b11 + 2) >> 2;
                int ci = chromaRow + (x >> 1);
                uPlane[ci] = (byte) (((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128);
                vPlane[ci] = (byte) (((112 * r - 94 * g - 18 * b + 128) >> 8) + 128);
            }
        }
    }

    public void writeTo(ByteBuffer target) {
        target.put(yPlane);
        target.put(uPlane);
        target.put(vPlane);
    }

    private void convertRect(ByteBuffer bgra, int x0, int y0, int x1, int y1) {
        int basePos = bgra.position();
        for (int y = y0; y < y1; y += 2) {
            int yNext = Math.min(y + 1, height - 1);
            int row0 = y * width;
            int row1 = yNext * width;
            int chromaRow = (y >> 1) * chromaWidth;
            for (int x = x0; x < x1; x += 2) {
                int xNext = Math.min(x + 1, width - 1);
                int p00 = basePos + (row0 + x) * 4;
                int p01 = basePos + (row0 + xNext) * 4;
                int p10 = basePos + (row1 + x) * 4;
                int p11 = basePos + (row1 + xNext) * 4;

                int b00 = bgra.get(p00) & 0xFF, g00 = bgra.get(p00 + 1) & 0xFF, r00 = bgra.get(p00 + 2) & 0xFF;
                int b01 = bgra.get(p01) & 0xFF, g01 = bgra.get(p01 + 1) & 0xFF, r01 = bgra.get(p01 + 2) & 0xFF;
                int b10 = bgra.get(p10) & 0xFF, g10 = bgra.get(p10 + 1) & 0xFF, r10 = bgra.get(p10 + 2) & 0xFF;
                int b11 = bgra.get(p11) & 0xFF, g11 = bgra.get(p11 + 1) & 0xFF, r11 = bgra.get(p11 + 2) & 0xFF;

                yPlane[row0 + x] = (byte) (((66 * r00 + 129 * g00 + 25 * b00 + 128) >> 8) + 16);
                yPlane[row0 + xNext] = (byte) (((66 * r01 + 129 * g01 + 25 * b01 + 128) >> 8) + 16);
                yPlane[row1 + x] = (byte) (((66 * r10 + 129 * g10 + 25 * b10 + 128) >> 8) + 16);
                yPlane[row1 + xNext] = (byte) (((66 * r11 + 129 * g11 + 25 * b11 + 128) >> 8) + 16);

                int r = (r00 + r01 + r10 + r11 + 2) >> 2;
                int g = (g00 + g01 + g10 + g11 + 2) >> 2;
                int b = (b00 + b01 + b10 + b11 + 2) >> 2;
                int ci = chromaRow + (x >> 1);
                uPlane[ci] = (byte) (((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128);
                vPlane[ci] = (byte) (((112 * r - 94 * g - 18 * b + 128) >> 8) + 128);
            }
        }
    }

    /**
     * Converts planar I420 bytes at {@code offset} into {@code BGRA} inside {@code out} (must have capacity {@code w*h*4}).
     */
    public static void toBgra(byte[] i420, int offset, int width, int height, ByteBuffer out) {
        int ySize = width * height;
        int cw = (width + 1) >> 1;
        int ch = (height + 1) >> 1;
        int uOff = offset + ySize;
        int vOff = uOff + cw * ch;
        out.clear();
        for (int y = 0; y < height; y++) {
            int yRow = offset + y * width;
            int cRow = (y >> 1) * cw;
            for (int x = 0; x < width; x++) {
                int cy = (i420[yRow + x] & 0xFF) - 16;
                int ci = cRow + (x >> 1);
                int cu = (i420[uOff + ci] & 0xFF) - 128;
                int cv = (i420[vOff + ci] & 0xFF) - 128;
                int c298 = 298 * Math.max(0, cy);
                int r = clampByte((c298 + 409 * cv + 128) >> 8);
                int g = clampByte((c298 - 100 * cu - 208 * cv + 128) >> 8);
                int b = clampByte((c298 + 516 * cu + 128) >> 8);
                out.put((byte) b).put((byte) g).put((byte) r).put((byte) 0xFF);
            }
        }
        out.flip();
    }

    private static int clampByte(int value) {
        return value < 0 ? 0 : Math.min(255, value);
    }
}
