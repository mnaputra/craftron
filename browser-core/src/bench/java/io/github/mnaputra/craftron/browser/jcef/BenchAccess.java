package io.github.mnaputra.craftron.browser.jcef;

/** Lets the benchmark run the same script on its pages as the mod does. */
public final class BenchAccess {
    private BenchAccess() {}

    public static String spatialAudio(float gain, float pan) {
        return SpatialAudioScript.build(gain, pan);
    }
}
