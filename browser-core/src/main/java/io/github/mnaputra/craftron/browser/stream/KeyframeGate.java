package io.github.mnaputra.craftron.browser.stream;

/**
 * Decides which VP8 video chunks may be fed into a viewer's {@code VideoDecoder} without corrupting reference state.
 * <p>
 * With two temporal layers ({@code L1T2}), dropping an upper-layer frame ({@code temporalLayer > 0}) does not break
 * subsequent base-layer frames, whereas dropping a base-layer frame requires waiting for the next keyframe.
 */
public final class KeyframeGate {
    private boolean synced;
    private int lastBaseIndex = -1;

    public boolean accept(boolean keyframe, int temporalLayer, int baseIndex) {
        if (keyframe) {
            synced = true;
            lastBaseIndex = baseIndex;
            return true;
        }
        if (!synced) {
            return false;
        }
        if (temporalLayer > 0) {
            return baseIndex == lastBaseIndex;
        }
        if (baseIndex == lastBaseIndex + 1) {
            lastBaseIndex = baseIndex;
            return true;
        }
        synced = false;
        return false;
    }

    public boolean isSynced() {
        return synced;
    }

    public void reset() {
        synced = false;
        lastBaseIndex = -1;
    }
}
