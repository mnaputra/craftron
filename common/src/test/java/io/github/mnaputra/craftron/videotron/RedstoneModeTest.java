package io.github.mnaputra.craftron.videotron;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedstoneModeTest {
    @Test
    void everySignalInEveryMode() {
        for (int signal = 0; signal <= RedstoneMode.MAX_SIGNAL; signal++) {
            for (boolean powered : new boolean[]{true, false}) {
                assertEquals(powered, RedstoneMode.IGNORE.isPowered(signal, powered));
                assertEquals(signal > 0, RedstoneMode.POWER_SWITCH.isPowered(signal, powered));
                assertEquals(signal > 0, RedstoneMode.PRESET_SELECTOR.isPowered(signal, powered));
            }
            assertEquals(RedstoneMode.NO_PRESET, RedstoneMode.IGNORE.presetFor(signal));
            assertEquals(RedstoneMode.NO_PRESET, RedstoneMode.POWER_SWITCH.presetFor(signal));
            assertEquals(signal, RedstoneMode.PRESET_SELECTOR.presetFor(signal));
        }
    }

    @Test
    void signalsOutOfRangeSelectNoInvalidPreset() {
        assertEquals(RedstoneMode.NO_PRESET, RedstoneMode.PRESET_SELECTOR.presetFor(-1));
        assertEquals(RedstoneMode.MAX_SIGNAL, RedstoneMode.PRESET_SELECTOR.presetFor(99));
    }

    @Test
    void onlyIgnoreLeavesPowerToThePlayer() {
        assertFalse(RedstoneMode.IGNORE.controlsPower());
        assertTrue(RedstoneMode.POWER_SWITCH.controlsPower());
        assertTrue(RedstoneMode.PRESET_SELECTOR.controlsPower());
    }

    @Test
    void cyclesAndDecodes() {
        RedstoneMode mode = RedstoneMode.IGNORE;
        for (RedstoneMode expected : RedstoneMode.values()) {
            assertEquals(expected, mode);
            assertEquals(expected, RedstoneMode.byOrdinal(expected.ordinal()));
            mode = mode.next();
        }
        assertEquals(RedstoneMode.IGNORE, mode);
        assertEquals(RedstoneMode.IGNORE, RedstoneMode.byOrdinal(-1));
        assertEquals(RedstoneMode.IGNORE, RedstoneMode.byOrdinal(3));
    }
}
