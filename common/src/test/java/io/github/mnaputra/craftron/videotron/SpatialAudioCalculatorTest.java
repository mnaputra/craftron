package io.github.mnaputra.craftron.videotron;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpatialAudioCalculatorTest {
    private static final double RADIUS = 24.0;

    @Test
    void gainFallsMonotonicallyFromFullToSilent() {
        assertEquals(1f, SpatialAudioCalculator.gain(0.0, RADIUS, 100, false));
        assertEquals(1f, SpatialAudioCalculator.gain(2.0, RADIUS, 100, false));
        assertEquals(0.5f, SpatialAudioCalculator.gain(13.0, RADIUS, 100, false), 1e-6f);

        float previous = 1f;
        for (double d = 2.5; d < RADIUS; d += 0.5) {
            float gain = SpatialAudioCalculator.gain(d, RADIUS, 100, false);
            assertTrue(gain < previous && gain > 0f, "distance " + d);
            previous = gain;
        }
    }

    @Test
    void silentAtAndBeyondRadiusOrWhenMuted() {
        assertEquals(0f, SpatialAudioCalculator.gain(RADIUS, RADIUS, 100, false));
        assertEquals(0f, SpatialAudioCalculator.gain(500.0, RADIUS, 100, false));
        assertEquals(0f, SpatialAudioCalculator.gain(0.0, RADIUS, 100, true));
        assertEquals(0f, SpatialAudioCalculator.gain(0.0, RADIUS, 0, false));
    }

    @Test
    void masterVolumeScalesGainAndIsClamped() {
        assertEquals(0.4f, SpatialAudioCalculator.gain(0.0, RADIUS, 40, false), 1e-6f);
        assertEquals(1f, SpatialAudioCalculator.gain(0.0, RADIUS, 250, false));
        assertEquals(0f, SpatialAudioCalculator.gain(0.0, RADIUS, -5, false));
    }

    /** Source is 10 blocks south (+Z) of the listener. */
    @ParameterizedTest
    @CsvSource({
            "0, 0",       // facing south: straight ahead
            "180, 0",     // facing north: directly behind
            "-180, 0",
            "90, -1",     // facing west: south is on the left
            "-90, 1",     // facing east: south is on the right
            "270, 1",
            "45, -0.70710678",
            "-45, 0.70710678",
            "450, -1"     // unwrapped yaw
    })
    void panFollowsPlayerYaw(float yaw, float expected) {
        assertEquals(expected, SpatialAudioCalculator.pan(yaw, 0.0, 0.0, 10.0), 1e-5f);
    }

    @Test
    void panIsCenteredForOverheadOrCoincidentSource() {
        assertEquals(0f, SpatialAudioCalculator.pan(37f, 0.0, 5.0, 0.0), 1e-6f);
        assertEquals(0f, SpatialAudioCalculator.pan(37f, 0.0, 0.0, 0.0));
    }
}
