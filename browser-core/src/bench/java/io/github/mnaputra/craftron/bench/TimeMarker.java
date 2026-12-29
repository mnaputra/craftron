package io.github.mnaputra.craftron.bench;

import java.nio.ByteBuffer;

/**
 * Reads which frame a painted viewer page shows: Chromium's paint callback carries no timestamp, so the page draws
 * the frame number as 32 black or white squares into its top left corner. Only the benchmark does this.
 */
final class TimeMarker {
    static final int BITS = 32;
    static final int CELL = 8;

    private TimeMarker() {}

    /** @return the number, or -1 if the squares are not clearly black or white */
    static long read(ByteBuffer bgra, int width) {
        long value = 0;
        for (int bit = 0; bit < BITS; bit++) {
            int offset = (CELL / 2 * width + bit * CELL + CELL / 2) * 4;
            int green = bgra.get(offset + 1) & 0xFF;
            if (green > 64 && green < 192) {
                return -1;
            }
            value = value << 1 | (green >= 192 ? 1 : 0);
        }
        return value;
    }
}
