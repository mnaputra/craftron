package io.github.mnaputra.craftron.browser.stream;

import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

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
    private int[] row0Scratch = new int[0];
    private int[] row1Scratch = new int[0];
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
        IntBuffer src = bgra.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        if (dirtyRects == null || dirtyRects.length == 0) {
            convertRect(src, 0, 0, width, height);
            return;
        }
        for (Rectangle r : dirtyRects) {
            if (r != null && r.width > 0 && r.height > 0) {
                int x0 = Math.max(0, r.x) & ~1;
                int y0 = Math.max(0, r.y) & ~1;
                int x1 = Math.min(width, (r.x + r.width + 1) & ~1);
                int y1 = Math.min(height, (r.y + r.height + 1) & ~1);
                if (x0 < x1 && y0 < y1) {
                    convertRect(src, x0, y0, x1, y1);
                }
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
        IntBuffer src = bgra.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        if (srcWidth == width && srcHeight == height) {
            convertRect(src, 0, 0, width, height);
            return;
        }
        if (cachedSrcWidth != srcWidth || cachedXMap == null) {
            int[] map = new int[width];
            for (int x = 0; x < width; x++) {
                map[x] = (int) (((long) x * srcWidth) / width);
            }
            cachedXMap = map;
            cachedSrcWidth = srcWidth;
        }
        ensureRowScratch(srcWidth);
        int[] xMap = cachedXMap;
        int[] sRow0 = row0Scratch;
        int[] sRow1 = row1Scratch;
        int prevSy0 = -1;
        int prevSy1 = -1;
        for (int y = 0; y < height; y += 2) {
            int yNext = Math.min(y + 1, height - 1);
            int sy0 = (int) (((long) y * srcHeight) / height);
            int sy1 = (int) (((long) yNext * srcHeight) / height);
            if (sy0 != prevSy0) {
                src.get(sy0 * srcWidth, sRow0, 0, srcWidth);
                prevSy0 = sy0;
            }
            if (sy1 != prevSy1) {
                src.get(sy1 * srcWidth, sRow1, 0, srcWidth);
                prevSy1 = sy1;
            }
            int row0 = y * width;
            int row1 = yNext * width;
            int chromaRow = (y >> 1) * chromaWidth;
            for (int x = 0; x < width; x += 2) {
                int xNext = Math.min(x + 1, width - 1);
                int sx0 = xMap[x];
                int sx1 = xMap[xNext];
                int p00 = sRow0[sx0];
                int p01 = sRow0[sx1];
                int p10 = sRow1[sx0];
                int p11 = sRow1[sx1];

                int b00 = p00 & 0xFF, g00 = (p00 >>> 8) & 0xFF, r00 = (p00 >>> 16) & 0xFF;
                int b01 = p01 & 0xFF, g01 = (p01 >>> 8) & 0xFF, r01 = (p01 >>> 16) & 0xFF;
                int b10 = p10 & 0xFF, g10 = (p10 >>> 8) & 0xFF, r10 = (p10 >>> 16) & 0xFF;
                int b11 = p11 & 0xFF, g11 = (p11 >>> 8) & 0xFF, r11 = (p11 >>> 16) & 0xFF;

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

    private void ensureRowScratch(int len) {
        if (row0Scratch.length < len) {
            row0Scratch = new int[len];
            row1Scratch = new int[len];
        }
    }

    private void convertRect(IntBuffer src, int x0, int y0, int x1, int y1) {
        int rectW = x1 - x0;
        ensureRowScratch(rectW);
        int[] sRow0 = row0Scratch;
        int[] sRow1 = row1Scratch;
        for (int y = y0; y < y1; y += 2) {
            int yNext = Math.min(y + 1, height - 1);
            int row0 = y * width;
            int row1 = yNext * width;
            src.get(row0 + x0, sRow0, 0, rectW);
            src.get(row1 + x0, sRow1, 0, rectW);
            int chromaRow = (y >> 1) * chromaWidth;
            for (int dx = 0; dx < rectW; dx += 2) {
                int x = x0 + dx;
                int dxNext = Math.min(dx + 1, rectW - 1);
                int xNext = Math.min(x + 1, width - 1);
                int p00 = sRow0[dx];
                int p01 = sRow0[dxNext];
                int p10 = sRow1[dx];
                int p11 = sRow1[dxNext];

                int b00 = p00 & 0xFF, g00 = (p00 >>> 8) & 0xFF, r00 = (p00 >>> 16) & 0xFF;
                int b01 = p01 & 0xFF, g01 = (p01 >>> 8) & 0xFF, r01 = (p01 >>> 16) & 0xFF;
                int b10 = p10 & 0xFF, g10 = (p10 >>> 8) & 0xFF, r10 = (p10 >>> 16) & 0xFF;
                int b11 = p11 & 0xFF, g11 = (p11 >>> 8) & 0xFF, r11 = (p11 >>> 16) & 0xFF;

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
     * Converts planar I420 bytes at {@code offset} into packed little-endian {@code BGRA} ints ({@code 0xFFRRGGBB})
     * inside {@code out} (must have length {@code >= width * height}).
     */
    public static int[] toBgraInts(byte[] i420, int offset, int width, int height, int[] out) {
        int ySize = width * height;
        int cw = (width + 1) >> 1;
        int ch = (height + 1) >> 1;
        int uOff = offset + ySize;
        int vOff = uOff + cw * ch;
        for (int y = 0; y < height; y++) {
            int yRow = offset + y * width;
            int outRow = y * width;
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
                out[outRow + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        return out;
    }

    /**
     * Converts planar I420 bytes at {@code offset} into {@code BGRA} inside {@code out} (must have capacity {@code w*h*4})
     * using bulk row writes instead of per-byte puts.
     */
    public static void toBgra(byte[] i420, int offset, int width, int height, ByteBuffer out) {
        int ySize = width * height;
        int cw = (width + 1) >> 1;
        int ch = (height + 1) >> 1;
        int uOff = offset + ySize;
        int vOff = uOff + cw * ch;
        out.clear();
        IntBuffer dst = out.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int[] row = new int[width];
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
                row[x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
            dst.put(row, 0, width);
        }
        out.position(ySize * 4);
        out.flip();
    }

    private static int clampByte(int value) {
        return value < 0 ? 0 : (value > 255 ? 255 : value);
    }
}
