package io.github.mnaputra.craftron.videotron;

/**
 * What the strongest redstone signal reaching any panel of a screen does.
 */
public enum RedstoneMode {
    /** Nothing. */
    IGNORE("ignore"),
    /** Any signal turns the screen on, no signal turns it off. */
    POWER_SWITCH("power_switch"),
    /** Signal strength 1 to 15 shows the preset with that number, no signal turns the screen off. */
    PRESET_SELECTOR("preset_selector");

    public static final int MAX_SIGNAL = 15;
    public static final int NO_PRESET = 0;

    private final String key;

    RedstoneMode(String key) {
        this.key = key;
    }

    public String translationKey() {
        return "screen.craftron.videotron.redstone." + key;
    }

    /** Whether redstone, and not the player, turns the screen on and off. */
    public boolean controlsPower() {
        return this != IGNORE;
    }

    public boolean isPowered(int signal, boolean currentlyPowered) {
        return controlsPower() ? signal > 0 : currentlyPowered;
    }

    /**
     * @return number of the preset to show, from 1 to {@value #MAX_SIGNAL}, or {@link #NO_PRESET}
     */
    public int presetFor(int signal) {
        return this == PRESET_SELECTOR ? Math.clamp(signal, 0, MAX_SIGNAL) : NO_PRESET;
    }

    public RedstoneMode next() {
        RedstoneMode[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

    public static RedstoneMode byOrdinal(int index) {
        RedstoneMode[] values = values();
        return index >= 0 && index < values.length ? values[index] : IGNORE;
    }
}
