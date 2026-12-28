package io.github.mnaputra.craftron.videotron;

import org.junit.jupiter.api.Test;

import static io.github.mnaputra.craftron.videotron.VideotronResolution.FHD_1920x1080;
import static io.github.mnaputra.craftron.videotron.VideotronResolution.HD_1280x720;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DisplayActivityTest {

    @Test
    void pausedGameStopsMediaAndRepainting() {
        DisplayActivity paused = DisplayActivity.evaluate(true, true, false, 5, HD_1280x720, 30, 24);
        assertTrue(paused.mediaPaused());
        assertTrue(paused.repaintPaused());

        DisplayActivity resumed = DisplayActivity.evaluate(false, true, false, 5, HD_1280x720, 30, 24);
        assertEquals(new DisplayActivity(false, false, 30), resumed);
    }

    @Test
    void mediaKeepsPlayingWhenOnlyTheScreenIsNotVisible() {
        for (DisplayActivity activity : new DisplayActivity[]{
                DisplayActivity.evaluate(false, false, false, 5, HD_1280x720, 30, 24),
                DisplayActivity.evaluate(false, true, true, 5, HD_1280x720, 30, 24),
                DisplayActivity.evaluate(false, true, false, 100, HD_1280x720, 30, 24)
        }) {
            assertTrue(activity.repaintPaused());
            assertFalse(activity.mediaPaused());
        }
    }

    @Test
    void highResolutionsAreCappedSeparately() {
        assertEquals(30, fps(5, HD_1280x720, 30, 24));
        assertEquals(24, fps(5, FHD_1920x1080, 30, 24));
        assertEquals(20, fps(5, FHD_1920x1080, 20, 24));
        assertEquals(15, fps(20, FHD_1920x1080, 30, 24));
        assertEquals(10, fps(20, HD_1280x720, 10, 24));
    }

    @Test
    void uploadPacingKeepsUpWithEveryPaintedFrame() {
        for (int fps : new int[]{30, 24, 15, 5}) {
            long interval = new DisplayActivity(false, false, fps).uploadIntervalMs();
            assertTrue(interval > 0 && interval <= 1000 / fps - 16, fps + " fps: " + interval + " ms");
        }
    }

    private static int fps(double distance, VideotronResolution resolution, int maxFps, int maxFpsHighRes) {
        return DisplayActivity.evaluate(false, true, false, distance, resolution, maxFps, maxFpsHighRes).fps();
    }
}
