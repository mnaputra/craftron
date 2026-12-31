package io.github.mnaputra.craftron.videotron;

/**
 * How much work a Videotron may cause right now.
 * <p>
 * Opening the pause menu ({@code ESC}) keeps media playing in all modes, throttled to {@link #PAUSED_MENU_FPS}
 * so video remains fluid behind the menu without starving the game.
 *
 * @param mediaPaused   whether page media is forcibly paused (kept {@code false} during pause menu)
 * @param repaintPaused Chromium barely repaints; media keeps playing unless {@code mediaPaused}
 * @param fps           repaint rate while repainting is not paused
 */
public record DisplayActivity(boolean mediaPaused, boolean repaintPaused, int fps) {
    /** Frame rate cap while the pause menu ({@code ESC}) is open. */
    public static final int PAUSED_MENU_FPS = 10;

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
        int effectiveCap = gamePaused ? Math.min(maxFps, PAUSED_MENU_FPS) : maxFps;
        return new DisplayActivity(
                false,
                !powered || outOfSight || distanceFps == AdaptiveFrameRate.PAUSED_FPS,
                Math.min(distanceFps, effectiveCap)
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
