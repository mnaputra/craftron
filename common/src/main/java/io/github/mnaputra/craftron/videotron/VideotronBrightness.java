package io.github.mnaputra.craftron.videotron;

/**
 * Display brightness and contrast presets applied in browser-core via a zero-cost 256-entry LUT.
 */
public enum VideotronBrightness {
    STANDARD(1.00f, 1.00f, "Brightness: Standard"),
    VIVID(1.16f, 1.12f, "Brightness: Vivid"),
    HIGH(1.32f, 1.20f, "Brightness: High"),
    CINEMA(0.92f, 1.18f, "Brightness: Cinema");

    private final float brightness;
    private final float contrast;
    private final String label;

    VideotronBrightness(float brightness, float contrast, String label) {
        this.brightness = brightness;
        this.contrast = contrast;
        this.label = label;
    }

    public float brightness() {
        return brightness;
    }

    public float contrast() {
        return contrast;
    }

    public String label() {
        return label;
    }

    public VideotronBrightness next() {
        VideotronBrightness[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

    public static VideotronBrightness byOrdinal(int index) {
        VideotronBrightness[] values = values();
        if (index < 0 || index >= values.length) {
            return VIVID;
        }
        return values[index];
    }
}
