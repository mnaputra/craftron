package io.github.mnaputra.craftron.stream;

/**
 * Synchronization mode of a multiplayer Videotron display.
 */
public enum SyncMode {
    /** Every player runs their own Chromium tab; server coordinates URL, playback timestamp, and scroll. */
    MODE_A_SHARED("screen.craftron.videotron.mode.a"),
    /** One elected host runs an isolated Chromium tab and streams VP8+Opus via the server relay to viewers. */
    MODE_B_HOST_STREAM("screen.craftron.videotron.mode.b");

    private final String translationKey;

    SyncMode(String translationKey) {
        this.translationKey = translationKey;
    }

    public String translationKey() {
        return translationKey;
    }

    public SyncMode toggle() {
        return this == MODE_A_SHARED ? MODE_B_HOST_STREAM : MODE_A_SHARED;
    }

    public static SyncMode byOrdinal(int ordinal) {
        SyncMode[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : MODE_A_SHARED;
    }
}
