package io.github.mnaputra.craftron.browser;

/**
 * Generates crisp procedural LED standby, downloading progress, and diagnostic frames
 * directly into a {@link BrowserFrameBuffer} so the in-world Videotron always displays
 * meaningful visual feedback before Chromium finishes booting.
 */
public final class TestPatternRenderer {
    private TestPatternRenderer() {}

    public static void renderStatusFrame(
            BrowserFrameBuffer target,
            int width,
            int height,
            BrowserStatus status,
            float progress01,
            boolean powered
    ) {
        int w = Math.max(64, width);
        int h = Math.max(64, height);
        int[] pixels = new int[w * h];

        if (!powered) {
            // Subtle dark powered-off LED diode matrix
            for (int y = 0; y < h; y++) {
                boolean gridY = (y % 8 == 0);
                for (int x = 0; x < w; x++) {
                    boolean gridX = (x % 8 == 0);
                    int c = (gridX || gridY) ? 0xFF0A0D12 : 0xFF11161F;
                    pixels[y * w + x] = c;
                }
            }
            target.updateFromArgb(pixels, w, h);
            return;
        }

        int accentColor = switch (status) {
            case READY -> 0xFF00E5B4;
            case DOWNLOADING, INITIALIZING -> 0xFF38BDF8;
            case FAILED -> 0xFFEF4444;
            default -> 0xFF64748B;
        };

        // Background gradient + LED pitch matrix
        for (int y = 0; y < h; y++) {
            float v = (float) y / h;
            int bgR = (int) (12 + 12 * v);
            int bgG = (int) (18 + 14 * v);
            int bgB = (int) (30 + 18 * v);
            for (int x = 0; x < w; x++) {
                boolean border = x < 4 || y < 4 || x >= w - 4 || y >= h - 4;
                if (border) {
                    pixels[y * w + x] = accentColor;
                } else if ((x % 6 == 0) || (y % 6 == 0)) {
                    pixels[y * w + x] = 0xFF0B101A;
                } else {
                    pixels[y * w + x] = (0xFF << 24) | (bgR << 16) | (bgG << 8) | bgB;
                }
            }
        }

        // SMPTE-inspired top accent bar
        int barH = Math.max(6, h / 16);
        int[] palette = {
                0xFF00E5B4, 0xFF38BDF8, 0xFF6366F1, 0xFFA855F7,
                0xFFEC4899, 0xFFF59E0B, 0xFF10B981
        };
        for (int y = 8; y < Math.min(h - 8, 8 + barH); y++) {
            for (int x = 8; x < w - 8; x++) {
                int idx = ((x - 8) * palette.length) / Math.max(1, (w - 16));
                idx = Math.min(palette.length - 1, Math.max(0, idx));
                pixels[y * w + x] = palette[idx];
            }
        }

        // Center progress bar
        int pbWidth = (int) (w * 0.65f);
        int pbHeight = Math.max(10, h / 14);
        int pbLeft = (w - pbWidth) / 2;
        int pbTop = (h - pbHeight) / 2;
        float clamped = Math.max(0f, Math.min(1f, progress01));
        int fillWidth = (int) (pbWidth * clamped);

        for (int y = pbTop; y < Math.min(h, pbTop + pbHeight); y++) {
            for (int x = pbLeft; x < Math.min(w, pbLeft + pbWidth); x++) {
                boolean frame = (x == pbLeft || x == pbLeft + pbWidth - 1 || y == pbTop || y == pbTop + pbHeight - 1);
                if (frame) {
                    pixels[y * w + x] = 0xFFE2E8F0;
                } else if (x - pbLeft < fillWidth) {
                    pixels[y * w + x] = accentColor;
                } else {
                    pixels[y * w + x] = 0xFF1E293B;
                }
            }
        }

        target.updateFromArgb(pixels, w, h);
    }
}
