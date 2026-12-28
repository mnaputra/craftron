package io.github.mnaputra.craftron.videotron;

/**
 * How much work a Videotron may cause right now.
 *
 * @param mediaPaused   the game is paused: media stops, nothing is uploaded, and spatial audio is not updated
 * @param repaintPaused Chromium barely repaints; media keeps playing unless {@code mediaPaused}
 * @param fps           repaint rate while repainting is not paused
 */
public record DisplayActivity(boolean mediaPaused, boolean repaintPaused, int fps) {
    private static final int HIGH_RES_PIXELS = 1280 * 720;

    /**
     * @param maxFps        frame rate cap up to 1280x720
     * @param maxFpsHighRes frame rate cap above that
     */
    public static DisplayActivity evaluate(
            boolean gamePaused,
            boolean powered,
            boolean outOfSight,
            double distance,
            VideotronResolution resolution,
            int maxFps,
            int maxFpsHighRes
    ) {
        int distanceFps = AdaptiveFrameRate.forDistance(distance);
        boolean highRes = resolution.width() * resolution.height() > HIGH_RES_PIXELS;
        int cap = highRes ? Math.min(maxFps, maxFpsHighRes) : maxFps;
        return new DisplayActivity(
                gamePaused,
                gamePaused || !powered || outOfSight || distanceFps == AdaptiveFrameRate.PAUSED_FPS,
                Math.min(distanceFps, cap)
        );
    }

    /**
     * Minimum time between two texture uploads. Chromium already paints at {@code fps}; this only stops bursts.
     * Half a frame, because painted frames are picked up at the pace of the game's own frames: anything close to
     * a whole frame would regularly skip one.
     */
    public long uploadIntervalMs() {
        return 500L / fps;
    }
}
