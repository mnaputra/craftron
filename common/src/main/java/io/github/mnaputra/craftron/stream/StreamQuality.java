package io.github.mnaputra.craftron.stream;

/**
 * Adaptive Mode B host encoding quality tiers (stepping down cleanly on upload/CPU pressure).
 */
public enum StreamQuality {
    HD_720P30(1280, 720, 30, 1500, "720p30"),
    SD_480P30(854, 480, 30, 800, "480p30"),
    SD_480P15(854, 480, 15, 450, "480p15"),
    FHD_1080P30(1920, 1080, 20, 2500, "1080p20 (Exp)"),
    QHD_1440P30(2560, 1440, 15, 3500, "1440p15 (Exp)");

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
            case QHD_1440P30 -> FHD_1080P30;
            case FHD_1080P30 -> HD_720P30;
            case HD_720P30 -> SD_480P30;
            case SD_480P30 -> SD_480P15;
            case SD_480P15 -> null;
        };
    }

    /**
     * Cycles through stream quality tiers in ascending order for the Remote GUI button.
     */
    public StreamQuality next() {
        return switch (this) {
            case SD_480P15 -> SD_480P30;
            case SD_480P30 -> HD_720P30;
            case HD_720P30 -> FHD_1080P30;
            case FHD_1080P30 -> QHD_1440P30;
            case QHD_1440P30 -> SD_480P15;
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
        if ("1080p30".equalsIgnoreCase(trimmed) || "1080p20".equalsIgnoreCase(trimmed) || "1080p".equalsIgnoreCase(trimmed)) {
            return FHD_1080P30;
        }
        if ("1440p30".equalsIgnoreCase(trimmed) || "1440p15".equalsIgnoreCase(trimmed) || "1440p".equalsIgnoreCase(trimmed)) {
            return QHD_1440P30;
        }
        for (StreamQuality q : values()) {
            if (q.label.equalsIgnoreCase(trimmed) || q.name().equalsIgnoreCase(trimmed)) {
                return q;
            }
        }
        return fallback;
    }
}
