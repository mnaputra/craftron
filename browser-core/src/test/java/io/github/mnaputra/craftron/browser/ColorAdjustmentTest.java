package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ColorAdjustmentTest {

    @Test
    void neutralOnlySwapsRedAndBlueAndMakesTransparentPixelsOpaque() {
        int[] pixels = {0xFF332211, 0x00CCBBAA, 0x80FF0001, 0x01000000};
        ColorAdjustment.NEUTRAL.convert(pixels, pixels.length);
        assertArrayEquals(new int[]{0xFF112233, 0xFFAABBCC, 0x800100FF, 0x01000000}, pixels);
    }

    @ParameterizedTest
    @CsvSource({"1.16, 1.12", "1.32, 1.20", "0.92, 1.18", "0.25, 0.5", "1.75, 1.75", "1.0, 1.1"})
    void adjustsEveryChannelValue(float brightness, float contrast) {
        for (int v = 0; v < 256; v++) {
            int expected = Math.clamp(Math.round(((v / 255.0 - 0.5) * contrast + 0.5) * brightness * 255.0), 0, 255);
            int inverse = 255 - v;
            int expectedInverse = Math.clamp(Math.round(((inverse / 255.0 - 0.5) * contrast + 0.5) * brightness * 255.0), 0, 255);
            int[] pixels = {0xFF000000 | v << 16 | inverse << 8 | v, 0xFF000000 | inverse << 16 | v << 8};
            ColorAdjustment.of(brightness, contrast).convert(pixels, 2);
            assertEquals(expected, pixels[0] & 0xFF, 1);
            assertEquals(expectedInverse, (pixels[0] >>> 8) & 0xFF, 1);
            assertEquals(expected, (pixels[0] >>> 16) & 0xFF, 1);
            assertEquals(expectedInverse, pixels[1] & 0xFF, 1);
            assertEquals(0xFF, pixels[0] >>> 24);
        }
    }

    @Test
    void convertsOnlyTheRequestedCount() {
        int[] pixels = {0xFF332211, 0xFF332211};
        ColorAdjustment.NEUTRAL.convert(pixels, 1);
        assertEquals(0xFF332211, pixels[1]);
    }
}
