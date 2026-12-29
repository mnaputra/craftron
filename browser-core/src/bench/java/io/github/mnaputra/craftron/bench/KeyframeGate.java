package io.github.mnaputra.craftron.bench;

/**
 * Decides which frames a decoder can still use after others were dropped on the way.
 * <p>
 * Frames of layer 0 build on the previous frame of layer 0, all others only on the latest frame of layer 0. Losing one
 * of the others therefore harms nothing, while losing a frame of layer 0 makes everything up to the next keyframe
 * useless. {@code baseIndex} counts the frames of layer 0, so that a gap in it shows which of the two happened.
 */
final class KeyframeGate {
    private boolean waiting = true;
    private int lastBase;

    /** @return whether to decode the frame; if not, {@link #isWaiting()} */
    boolean accept(boolean keyframe, int layer, int baseIndex) {
        if (keyframe) {
            waiting = false;
        } else if (baseIndex != (layer == 0 ? lastBase + 1 : lastBase)) {
            waiting = true;
        }
        if (waiting) {
            return false;
        }
        lastBase = baseIndex;
        return true;
    }

    /** Whether nothing can be shown until the next keyframe. */
    boolean isWaiting() {
        return waiting;
    }
}
