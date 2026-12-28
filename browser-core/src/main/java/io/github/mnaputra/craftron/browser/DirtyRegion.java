package io.github.mnaputra.craftron.browser;

/**
 * Small set of changed rectangles. Distant changes stay separate, so two tiny updates in opposite corners
 * do not turn into one screen-sized upload.
 */
final class DirtyRegion {
    static final int MAX_RECTS = 8;
    private static final int FULL_THRESHOLD_PERCENT = 55;

    private final int[] x0 = new int[MAX_RECTS];
    private final int[] y0 = new int[MAX_RECTS];
    private final int[] x1 = new int[MAX_RECTS];
    private final int[] y1 = new int[MAX_RECTS];
    private int count;
    private int width;
    private int height;

    @FunctionalInterface
    interface RectConsumer {
        void accept(int x, int y, int width, int height);
    }

    /**
     * Resizes the covered frame and marks all of it dirty.
     */
    void setFull(int frameWidth, int frameHeight) {
        width = frameWidth;
        height = frameHeight;
        count = 1;
        x0[0] = 0;
        y0[0] = 0;
        x1[0] = frameWidth;
        y1[0] = frameHeight;
    }

    void clear() {
        count = 0;
    }

    boolean isEmpty() {
        return count == 0;
    }

    void copyFrom(DirtyRegion other) {
        width = other.width;
        height = other.height;
        count = other.count;
        System.arraycopy(other.x0, 0, x0, 0, count);
        System.arraycopy(other.y0, 0, y0, 0, count);
        System.arraycopy(other.x1, 0, x1, 0, count);
        System.arraycopy(other.y1, 0, y1, 0, count);
    }

    void add(int x, int y, int rectWidth, int rectHeight) {
        int left = Math.clamp(x, 0, width);
        int top = Math.clamp(y, 0, height);
        int right = Math.clamp((long) x + rectWidth, left, width);
        int bottom = Math.clamp((long) y + rectHeight, top, height);
        if (left == right || top == bottom) {
            return;
        }

        int i = 0;
        while (i < count) {
            boolean overflow = count == MAX_RECTS && i == cheapestMerge(left, top, right, bottom);
            if (overflow || mergeCost(i, left, top, right, bottom) <= 0) {
                left = Math.min(left, x0[i]);
                top = Math.min(top, y0[i]);
                right = Math.max(right, x1[i]);
                bottom = Math.max(bottom, y1[i]);
                removeAt(i);
                i = 0; // The grown rectangle may now reach ones it did not before
            } else {
                i++;
            }
        }
        x0[count] = left;
        y0[count] = top;
        x1[count] = right;
        y1[count] = bottom;
        count++;

        long dirtyPixels = 0;
        for (int r = 0; r < count; r++) {
            dirtyPixels += area(x0[r], y0[r], x1[r], y1[r]);
        }
        if (dirtyPixels * 100 > (long) width * height * FULL_THRESHOLD_PERCENT) {
            setFull(width, height);
        }
    }

    void forEach(RectConsumer consumer) {
        for (int i = 0; i < count; i++) {
            consumer.accept(x0[i], y0[i], x1[i] - x0[i], y1[i] - y0[i]);
        }
    }

    /**
     * Extra pixels touched by merging rectangle {@code i} with the given one instead of keeping both.
     */
    private long mergeCost(int i, int left, int top, int right, int bottom) {
        long union = area(Math.min(left, x0[i]), Math.min(top, y0[i]), Math.max(right, x1[i]), Math.max(bottom, y1[i]));
        return union - area(x0[i], y0[i], x1[i], y1[i]) - area(left, top, right, bottom);
    }

    private int cheapestMerge(int left, int top, int right, int bottom) {
        int best = 0;
        for (int i = 1; i < count; i++) {
            if (mergeCost(i, left, top, right, bottom) < mergeCost(best, left, top, right, bottom)) {
                best = i;
            }
        }
        return best;
    }

    private void removeAt(int i) {
        count--;
        x0[i] = x0[count];
        y0[i] = y0[count];
        x1[i] = x1[count];
        y1[i] = y1[count];
    }

    private static long area(int left, int top, int right, int bottom) {
        return (long) (right - left) * (bottom - top);
    }
}
