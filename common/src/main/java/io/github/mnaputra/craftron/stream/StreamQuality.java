package io.github.mnaputra.craftron.stream;

/**
 * Adaptive Mode B host encoding quality tiers (stepping down cleanly on upload/CPU pressure).
 */
public enum StreamQuality {
    HD_720P30(1280, 720, 30, 1500, "720p30"),
    SD_480P30(854, 480, 30, 800, "480p30"),
    SD_480P15(854, 480, 15, 450, "480p15");

    private final int width;
    private final int height;
    private final int fps;
    private final int bitrateKbps;
    private final String label;

    StreamQuality(int width, int height, int fps, int bitrateKbps, String label) {
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.bitrateKbps = bitrateKbps;
        this.label = label;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int fps() {
        return fps;
    }

    public int bitrateKbps(int maxServerKbps) {
        return Math.min(bitrateKbps, Math.max(300, maxServerKbps));
    }

    public String label() {
        return label;
    }

    /**
     * @return the next lower quality tier, or {@code null} if already at the lowest tier
     */
    public StreamQuality stepDown() {
        return switch (this) {
            case HD_720P30 -> SD_480P30;
            case SD_480P30 -> SD_480P15;
            case SD_480P15 -> null;
        };
    }

    public static StreamQuality byOrdinal(int ordinal) {
        StreamQuality[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : HD_720P30;
    }

    public static StreamQuality parse(String value, StreamQuality fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String trimmed = value.trim();
        for (StreamQuality q : values()) {
            if (q.label.equalsIgnoreCase(trimmed) || q.name().equalsIgnoreCase(trimmed)) {
                return q;
            }
        }
        return fallback;
    }
}
