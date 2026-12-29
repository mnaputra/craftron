package io.github.mnaputra.craftron.videotron;

/**
 * Pure-math distance attenuation and stereo panning for Videotron audio.
 */
public final class SpatialAudioCalculator {
    public static final int MAX_VOLUME_PERCENT = 100;

    /** Within this many blocks the screen plays at its full master volume. */
    public static final double FULL_VOLUME_DISTANCE = 2.0;

    private SpatialAudioCalculator() {}

    /**
     * Smoothstep falloff from full volume at {@link #FULL_VOLUME_DISTANCE} to silence at {@code audioRadius},
     * scaled by the screen's master volume.
     *
     * @return gain in {@code [0..1]}
     */
    public static float gain(double distance, double audioRadius, int volumePercent, boolean muted) {
        if (muted || distance >= audioRadius) {
            return 0f;
        }
        double span = Math.max(1.0e-6, audioRadius - FULL_VOLUME_DISTANCE);
        double t = Math.clamp((distance - FULL_VOLUME_DISTANCE) / span, 0.0, 1.0);
        double falloff = 1.0 - t * t * (3.0 - 2.0 * t);
        return (float) (falloff * clampVolume(volumePercent) / MAX_VOLUME_PERCENT);
    }

    /**
     * Projects the direction towards the sound source onto the listener's right-hand vector.
     *
     * @param yawDegrees Minecraft yaw (0 = south, 90 = west)
     * @param dx         source minus listener X (likewise {@code dy}, {@code dz})
     * @return pan in {@code [-1..1]}, from fully left to fully right
     */
    public static float pan(float yawDegrees, double dx, double dy, double dz) {
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.0e-4) {
            return 0f;
        }
        double yaw = Math.toRadians(yawDegrees);
        double rightX = -Math.cos(yaw);
        double rightZ = -Math.sin(yaw);
        return (float) Math.clamp((rightX * dx + rightZ * dz) / length, -1.0, 1.0);
    }

    /**
     * Pan of a whole screen. The pieces of a screen that bends around the listener balance each other.
     */
    public static float pan(float yawDegrees, ScreenPlacement screen, double x, double y, double z) {
        double pan = 0;
        for (ScreenPlacement.Facet facet : screen.facets()) {
            ScreenPlacement.Vector center = facet.point(facet.start() + facet.width() / 2, screen.height() / 2, 0);
            pan += pan(yawDegrees, center.x() - x, center.y() - y, center.z() - z) * (facet.width() / screen.length());
        }
        return (float) Math.clamp(pan, -1.0, 1.0);
    }

    public static int clampVolume(int volumePercent) {
        return Math.clamp(volumePercent, 0, MAX_VOLUME_PERCENT);
    }
}
