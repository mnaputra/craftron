package io.github.mnaputra.craftron.videotron;

/**
 * How much work a Videotron may cause right now.
 *
 * @param mediaPaused   the game is paused: media stops, nothing is uploaded, and spatial audio is not updated
 * @param repaintPaused Chromium barely repaints; media keeps playing unless {@code mediaPaused}
 * @param fps           repaint rate while repainting is not paused
 */
public record DisplayActivity(boolean mediaPaused, boolean repaintPaused, int fps) {
    /**
     * @param outOfSight nobody can see the screen, wherever it is
     * @param maxFps     frame rate cap
     */
    public static DisplayActivity evaluate(
            boolean gamePaused,
            boolean powered,
            boolean outOfSight,
            double distance,
            int maxFps
    ) {
        int distanceFps = AdaptiveFrameRate.forDistance(distance);
        return new DisplayActivity(
                gamePaused,
                gamePaused || !powered || outOfSight || distanceFps == AdaptiveFrameRate.PAUSED_FPS,
                Math.min(distanceFps, maxFps)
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
