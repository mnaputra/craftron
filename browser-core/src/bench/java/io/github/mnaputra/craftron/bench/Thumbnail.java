package io.github.mnaputra.craftron.bench;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * Average brightness and color of a grid of cells, small enough to send along with every frame. Comparing the
 * thumbnails before encoding and after decoding shows damaged, swapped, or wrongly colored pictures.
 */
final class Thumbnail {
    static final int COLUMNS = 16;
    static final int ROWS = 9;
    static final int BYTES = COLUMNS * ROWS * 3;
    /** The viewer page draws the time of a frame over its top rows, see {@link TimeMarker}. */
    static final int SKIPPED_TOP = 16;
    private static final int STEP = 4;

    private Thumbnail() {}

    /** @return blue, green, and red of every cell */
    static byte[] of(ByteBuffer bgra, int width, int height) {
        IntBuffer pixels = bgra.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        byte[] result = new byte[BYTES];
        int usable = height - SKIPPED_TOP;
        for (int row = 0; row < ROWS; row++) {
            for (int column = 0; column < COLUMNS; column++) {
                long blue = 0;
                long green = 0;
                long red = 0;
                int count = 0;
                for (int y = SKIPPED_TOP + usable * row / ROWS; y < SKIPPED_TOP + usable * (row + 1) / ROWS; y += STEP) {
                    for (int x = width * column / COLUMNS; x < width * (column + 1) / COLUMNS; x += STEP) {
                        int p = pixels.get(y * width + x);
                        blue += p & 0xFF;
                        green += p >> 8 & 0xFF;
                        red += p >> 16 & 0xFF;
                        count++;
                    }
                }
                int cell = (row * COLUMNS + column) * 3;
                result[cell] = (byte) (blue / count);
                result[cell + 1] = (byte) (green / count);
                result[cell + 2] = (byte) (red / count);
            }
        }
        return result;
    }

    /** Mean difference per color value, 0 to 255. */
    static double difference(byte[] a, byte[] b) {
        long sum = 0;
        for (int i = 0; i < BYTES; i++) {
            sum += Math.abs((a[i] & 0xFF) - (b[i] & 0xFF));
        }
        return (double) sum / BYTES;
    }

    static int brightness(byte[] thumbnail, int column, int row) {
        int cell = (row * COLUMNS + column) * 3;
        return ((thumbnail[cell] & 0xFF) + (thumbnail[cell + 1] & 0xFF) + (thumbnail[cell + 2] & 0xFF)) / 3;
    }
}
