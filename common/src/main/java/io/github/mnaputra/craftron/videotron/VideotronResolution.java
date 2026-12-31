package io.github.mnaputra.craftron.videotron;

/**
 * Standard viewport resolution presets for a Craftron Videotron Chromium instance.
 */
public enum VideotronResolution {
    SD_640x360(640, 360, "640x360 (Low)"),
    HD_1280x720(1280, 720, "1280x720 (HD)"),
    FHD_1920x1080(1920, 1080, "1920x1080 (Full HD)"),
    SQUARE_1024(1024, 1024, "1024x1024 (1:1)"),
    ULTRAWIDE_1680x720(1680, 720, "1680x720 (21:9)"),
    QHD_2560x1440(2560, 1440, "2560x1440 (1440p Exp)");

    private final int width;
    private final int height;
    private final String label;

    VideotronResolution(int width, int height, String label) {
        this.width = width;
        this.height = height;
        this.label = label;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public String label() {
        return label;
    }

    public VideotronResolution next() {
        VideotronResolution[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

    public static VideotronResolution byOrdinal(int index) {
        VideotronResolution[] values = values();
        if (index < 0 || index >= values.length) {
            return HD_1280x720;
        }
        return values[index];
    }
}
