package io.github.mnaputra.craftron.videotron;

/**
 * Distance tiers for the Chromium repaint rate of a Videotron.
 */
public final class AdaptiveFrameRate {
    /** Rate of a paused screen: beyond {@link #FAR_DISTANCE} or out of sight. */
    public static final int PAUSED_FPS = 1;

    private static final double NEAR_DISTANCE = 16.0;
    private static final double MID_DISTANCE = 40.0;
    private static final double FAR_DISTANCE = 80.0;

    private AdaptiveFrameRate() {}

    public static int forDistance(double distance) {
        if (distance < NEAR_DISTANCE) return 30;
        if (distance < MID_DISTANCE) return 15;
        if (distance <= FAR_DISTANCE) return 5;
        return PAUSED_FPS;
    }
}
