package io.github.mnaputra.craftron.bench;

import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * Keeps the latest picture of a page as I420 (BT.601, limited range), the format VP8 encodes. It takes 1.5 bytes per
 * pixel instead of 4, and only the parts of the page that changed are converted.
 */
final class I420Frame {
    private final int width;
    private final int height;
    private final int chromaWidth;
    private final byte[] luma;
    private final byte[] chromaU;
    private final byte[] chromaV;
    private final int[] upper;
    private final int[] lower;

    I420Frame(int width, int height) {
        this.width = width;
        this.height = height;
        this.chromaWidth = (width + 1) / 2;
        int chromaHeight = (height + 1) / 2;
        this.luma = new byte[width * height];
        this.chromaU = new byte[chromaWidth * chromaHeight];
        this.chromaV = new byte[chromaWidth * chromaHeight];
        this.upper = new int[width + 1];
        this.lower = new int[width + 1];
    }

    static int byteCount(int width, int height) {
        return width * height + 2 * ((width + 1) / 2) * ((height + 1) / 2);
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    /**
     * @param bgra       the whole page
     * @param dirtyRects parts that changed since the previous call; {@code null} or empty for everything
     */
    void update(ByteBuffer bgra, Rectangle[] dirtyRects) {
        Rectangle page = new Rectangle(0, 0, width, height);
        IntBuffer pixels = bgra.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        if (dirtyRects == null || dirtyRects.length == 0) {
            convert(pixels, page);
            return;
        }
        for (Rectangle dirty : dirtyRects) {
            // Four pixels share one chroma value, so whole pairs of columns and rows are converted
            int left = dirty.x & ~1;
            int top = dirty.y & ~1;
            Rectangle pairs = new Rectangle(
                    left, top, ((dirty.x + dirty.width + 1) & ~1) - left, ((dirty.y + dirty.height + 1) & ~1) - top);
            convert(pixels, pairs.intersection(page));
        }
    }

    private void convert(IntBuffer pixels, Rectangle area) {
        for (int y = area.y; y < area.y + area.height; y += 2) {
            boolean lastRow = y + 1 >= height;
            pixels.get(y * width + area.x, upper, 0, area.width);
            pixels.get((lastRow ? y : y + 1) * width + area.x, lower, 0, area.width);
            upper[area.width] = upper[area.width - 1];
            lower[area.width] = lower[area.width - 1];
            convertLuma(upper, y * width + area.x, area.width);
            if (!lastRow) {
                convertLuma(lower, (y + 1) * width + area.x, area.width);
            }
            convertChroma((y / 2) * chromaWidth + area.x / 2, (area.width + 1) / 2);
        }
    }

    private void convertLuma(int[] row, int target, int count) {
        for (int i = 0; i < count; i++) {
            int p = row[i];
            luma[target + i] = (byte) (((66 * (p >> 16 & 0xFF) + 129 * (p >> 8 & 0xFF) + 25 * (p & 0xFF) + 128) >> 8) + 16);
        }
    }

    private void convertChroma(int target, int count) {
        for (int i = 0; i < count; i++) {
            int a = upper[2 * i];
            int b = upper[2 * i + 1];
            int c = lower[2 * i];
            int d = lower[2 * i + 1];
            // Red and blue lie 16 bits apart, so both are summed in one step
            int redBlue = (a & 0xFF00FF) + (b & 0xFF00FF) + (c & 0xFF00FF) + (d & 0xFF00FF);
            int green = (a >> 8 & 0xFF) + (b >> 8 & 0xFF) + (c >> 8 & 0xFF) + (d >> 8 & 0xFF);
            int red = redBlue >>> 16;
            int blue = redBlue & 0xFFFF;
            chromaU[target + i] = (byte) (((-38 * red - 74 * green + 112 * blue + 512) >> 10) + 128);
            chromaV[target + i] = (byte) (((112 * red - 94 * green - 18 * blue + 512) >> 10) + 128);
        }
    }

    /** The way back, for decoded pictures. {@code target} is filled from its start. */
    static void toBgra(byte[] source, int offset, int width, int height, ByteBuffer target) {
        IntBuffer pixels = target.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int chromaWidth = (width + 1) / 2;
        int chromaU = offset + width * height;
        int chromaV = chromaU + chromaWidth * ((height + 1) / 2);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            int lumaRow = offset + y * width;
            int chromaRow = y / 2 * chromaWidth;
            for (int x = 0; x < width; x++) {
                int l = 298 * ((source[lumaRow + x] & 0xFF) - 16) + 128;
                int u = (source[chromaU + chromaRow + (x >> 1)] & 0xFF) - 128;
                int v = (source[chromaV + chromaRow + (x >> 1)] & 0xFF) - 128;
                int red = Math.clamp(l + 409 * v >> 8, 0, 255);
                int green = Math.clamp(l - 100 * u - 208 * v >> 8, 0, 255);
                int blue = Math.clamp(l + 516 * u >> 8, 0, 255);
                row[x] = 0xFF000000 | red << 16 | green << 8 | blue;
            }
            pixels.put(y * width, row);
        }
    }

    void writeTo(ByteBuffer target) {
        target.put(luma).put(chromaU).put(chromaV);
    }
}
