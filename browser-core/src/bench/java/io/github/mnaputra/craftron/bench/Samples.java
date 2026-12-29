package io.github.mnaputra.craftron.bench;

import java.util.Arrays;

/** Collects numbers from several threads. */
final class Samples {
    private double[] values = new double[1024];
    private int count;

    synchronized void add(double value) {
        if (count == values.length) {
            values = Arrays.copyOf(values, count * 2);
        }
        values[count++] = value;
    }

    synchronized void clear() {
        count = 0;
    }

    synchronized int count() {
        return count;
    }

    /** @param share 0 to 1; 0.5 is the median */
    synchronized double percentile(double share) {
        if (count == 0) {
            return Double.NaN;
        }
        double[] sorted = Arrays.copyOf(values, count);
        Arrays.sort(sorted);
        return sorted[(int) Math.round(share * (count - 1))];
    }

    synchronized double mean() {
        return Arrays.stream(values, 0, count).average().orElse(Double.NaN);
    }
}
