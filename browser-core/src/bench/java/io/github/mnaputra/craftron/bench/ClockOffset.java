package io.github.mnaputra.craftron.bench;

/**
 * Relates the clock of a web page to that of this process, given messages the page stamped with its own clock. The
 * message that traveled fastest tells the difference best.
 */
final class ClockOffset {
    private double smallest = Double.POSITIVE_INFINITY;

    synchronized void observe(double pageMs, double receivedMs) {
        smallest = Math.min(smallest, receivedMs - pageMs);
    }

    synchronized boolean isKnown() {
        return smallest != Double.POSITIVE_INFINITY;
    }

    synchronized double toLocalMs(double pageMs) {
        return pageMs + smallest;
    }
}
