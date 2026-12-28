package io.github.mnaputra.craftron.browser;

/**
 * Converts CEF's BGRA pixels to RGBA while applying brightness and contrast, one packed 32-bit pixel at a time.
 * Pixels are read and written little-endian: {@code 0xAARRGGBB} in, {@code 0xAABBGGRR} out.
 * <p>
 * Uses 16.16 fixed-point arithmetic instead of a lookup table, and no branches, because the JIT can vectorize
 * that but not table lookups.
 */
final class ColorAdjustment {
    static final ColorAdjustment NEUTRAL = of(1.0f, 1.0f);

    private final float brightness;
    private final float contrast;
    /** {@code out = (in * scale + offset) >> 16}, limited to 0..255. */
    private final int scale;
    private final int offset;

    private ColorAdjustment(float brightness, float contrast) {
        this.brightness = brightness;
        this.contrast = contrast;
        // ((in / 255 - 0.5) * contrast + 0.5) * brightness * 255, plus 0.5 for rounding
        this.scale = Math.round(brightness * contrast * 65536.0f);
        this.offset = Math.round((127.5f * brightness * (1.0f - contrast) + 0.5f) * 65536.0f);
    }

    static ColorAdjustment of(float brightness, float contrast) {
        return new ColorAdjustment(Math.clamp(brightness, 0.25f, 1.75f), Math.clamp(contrast, 0.50f, 1.75f));
    }

    boolean isCloseTo(ColorAdjustment other) {
        return Math.abs(brightness - other.brightness) < 0.005f && Math.abs(contrast - other.contrast) < 0.005f;
    }

    /**
     * Converts pixels in place. Fully transparent pixels become opaque, as a page without a background is.
     */
    void convert(int[] pixels, int count) {
        if (brightness == 1.0f && contrast == 1.0f) {
            for (int i = 0; i < count; i++) {
                int p = pixels[i];
                pixels[i] = alpha(p) | (p & 0xFF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16);
            }
            return;
        }
        int m = scale;
        int k = offset;
        for (int i = 0; i < count; i++) {
            int p = pixels[i];
            int r = Math.max(0, Math.min(255, (((p >>> 16) & 0xFF) * m + k) >> 16));
            int g = Math.max(0, Math.min(255, (((p >>> 8) & 0xFF) * m + k) >> 16));
            int b = Math.max(0, Math.min(255, ((p & 0xFF) * m + k) >> 16));
            pixels[i] = alpha(p) | (b << 16) | (g << 8) | r;
        }
    }

    private static int alpha(int pixel) {
        return (pixel & 0xFF000000) | (((pixel >>> 24) - 1) & 0xFF000000); // 0 - 1 has all alpha bits set
    }
}
