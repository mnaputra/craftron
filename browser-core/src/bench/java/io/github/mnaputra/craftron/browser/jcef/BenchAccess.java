package io.github.mnaputra.craftron.browser.jcef;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

/** Lets the benchmark use the same script and the same way to quit as the mod. */
public final class BenchAccess {
    private BenchAccess() {}

    public static String spatialAudio(float gain, float pan) {
        return SpatialAudioScript.build(gain, pan);
    }

    public static void disposeAfterPages(Collection<CompletableFuture<Void>> pages, long timeoutMillis, Runnable dispose) {
        JcefBrowserEngine.disposeAfterPages(pages, timeoutMillis, dispose);
    }
}
