package io.github.mnaputra.craftron.videotron;

/**
 * Controls the micro-LED dot-matrix pixel pitch overlay rendered on top of the Videotron surface.
 */
public enum LedPixelStyle {
    OFF("LED Grid: Off"),
    SUBTLE("LED Grid: Subtle"),
    VIVID("LED Grid: Vivid");

    private final String label;

    LedPixelStyle(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public LedPixelStyle next() {
        LedPixelStyle[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

    public static LedPixelStyle byOrdinal(int index) {
        LedPixelStyle[] values = values();
        if (index < 0 || index >= values.length) {
            return SUBTLE;
        }
        return values[index];
    }
}
