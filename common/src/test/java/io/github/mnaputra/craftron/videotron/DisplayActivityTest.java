package io.github.mnaputra.craftron.videotron;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DisplayActivityTest {

    @Test
    void pausedGameKeepsMediaPlayingAtThrottledFps() {
        DisplayActivity paused = DisplayActivity.evaluate(true, true, false, 5, 30);
        assertFalse(paused.mediaPaused());
        assertFalse(paused.repaintPaused());
        assertEquals(DisplayActivity.PAUSED_MENU_FPS, paused.fps());

        DisplayActivity pausedLowCap = DisplayActivity.evaluate(true, true, false, 5, 5);
        assertEquals(5, pausedLowCap.fps());

        DisplayActivity resumed = DisplayActivity.evaluate(false, true, false, 5, 30);
        assertEquals(new DisplayActivity(false, false, 30), resumed);
    }

    @Test
    void mediaKeepsPlayingWhenOnlyTheScreenIsNotVisible() {
        for (DisplayActivity activity : new DisplayActivity[]{
                DisplayActivity.evaluate(false, false, false, 5, 30),
                DisplayActivity.evaluate(false, true, true, 5, 30),
                DisplayActivity.evaluate(false, true, false, 100, 30)
        }) {
            assertTrue(activity.repaintPaused());
            assertFalse(activity.mediaPaused());
        }
    }

    @Test
    void distanceAndCapBothLimitTheFrameRate() {
        assertEquals(30, fps(5, 30));
        assertEquals(24, fps(5, 24));
        assertEquals(15, fps(20, 24));
        assertEquals(10, fps(20, 10));
    }

    @Test
    void uploadPacingKeepsUpWithEveryPaintedFrame() {
        for (int fps : new int[]{30, 24, 15, 5}) {
            long interval = new DisplayActivity(false, false, fps).uploadIntervalMs();
            assertTrue(interval > 0 && interval <= 1000 / fps - 16, fps + " fps: " + interval + " ms");
        }
    }

    private static int fps(double distance, int maxFps) {
        return DisplayActivity.evaluate(false, true, false, distance, maxFps).fps();
    }
}
