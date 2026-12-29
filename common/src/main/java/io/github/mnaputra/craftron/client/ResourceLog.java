package io.github.mnaputra.craftron.client;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.ResourceMonitor;

import java.util.concurrent.CompletableFuture;
import java.util.function.LongFunction;

/**
 * Writes resource usage to the game log. Measuring happens on a background thread, and a computer it does not work
 * on only loses the log lines.
 */
final class ResourceLog {
    /** Created by the first measurement; not touched here while one is running. */
    private ResourceMonitor monitor;
    private volatile boolean unavailable;
    private CompletableFuture<Void> measuring = CompletableFuture.completedFuture(null);
    private long loggedMs = System.currentTimeMillis();

    /** Warns once if the launcher gives the game more memory than is good for this computer. */
    void checkMemorySettings() {
        measure(() -> monitor.memoryWarning().ifPresent(CraftronConstants.LOGGER::warn));
    }

    /**
     * @param intervalSeconds time between two log lines, 0 for none
     * @param screens         describes what the screens did in the given number of milliseconds
     */
    void tick(int intervalSeconds, LongFunction<String> screens) {
        long now = System.currentTimeMillis();
        long elapsedMs = now - loggedMs;
        if (intervalSeconds <= 0 || unavailable || !measuring.isDone()) {
            return;
        }
        if (monitor == null) {
            measure(() -> {}); // CPU usage needs a starting point
            return;
        }
        if (elapsedMs < intervalSeconds * 1000L) {
            return;
        }
        loggedMs = now;
        String activity = screens.apply(elapsedMs);
        measure(() -> CraftronConstants.LOGGER.info("[Resources] {} | {}", monitor.sample(), activity));
    }

    private void measure(Runnable measurement) {
        measuring = measuring.thenRunAsync(() -> {
            if (monitor == null) {
                monitor = new ResourceMonitor();
            }
            measurement.run();
        }).exceptionally(failure -> {
            unavailable = true;
            CraftronConstants.LOGGER.warn("Could not measure resource usage", failure);
            return null;
        });
    }
}
