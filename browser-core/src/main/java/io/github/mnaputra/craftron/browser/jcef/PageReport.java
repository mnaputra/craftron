package io.github.mnaputra.craftron.browser.jcef;

import io.github.mnaputra.craftron.browser.PageState.MediaState;

/**
 * One message of {@link PageSyncScript}. Any website can send these, so nothing in them is trusted to be sane.
 *
 * @param document  random number of the reporting document, which tells a reloaded page from the one before
 * @param media     main media of the reporting document, or {@code null}
 * @param mediaArea its size on the page, used to choose between the documents of a page
 */
record PageReport(
        long document,
        int scrollX,
        int scrollY,
        MediaState media,
        double mediaArea,
        long observedNanos
) {
    private static final int MAX_LENGTH = 256;
    private static final int MAX_SCROLL = 10_000_000;
    private static final int FIELDS_WITHOUT_MEDIA = 4;
    private static final int FIELDS_WITH_MEDIA = 12;

    /**
     * @return the parsed report, or {@code null} if the message is malformed
     */
    static PageReport parse(String message, long nowNanos) {
        if (message == null || message.length() > MAX_LENGTH) {
            return null;
        }
        String[] parts = message.split(",", -1);
        boolean hasMedia = parts.length == FIELDS_WITH_MEDIA;
        if (!hasMedia && parts.length != FIELDS_WITHOUT_MEDIA) {
            return null;
        }
        double[] values = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                values[i] = Double.parseDouble(parts[i]);
            } catch (NumberFormatException e) {
                return null;
            }
            if (!Double.isFinite(values[i])) {
                return null;
            }
        }
        long document = (long) values[0];
        int scrollX = (int) Math.clamp(values[1], 0, MAX_SCROLL);
        int scrollY = (int) Math.clamp(values[2], 0, MAX_SCROLL);
        if (!hasMedia) {
            return new PageReport(document, scrollX, scrollY, null, 0, nowNanos);
        }
        double duration = values[9] < 0 ? Double.POSITIVE_INFINITY : values[9];
        MediaState media = new MediaState(
                values[5] != 0,
                values[6] != 0,
                values[7] != 0,
                Math.max(0, values[8]),
                duration,
                Math.clamp(values[10], 0.0625, 16),
                (int) values[11],
                nowNanos
        );
        return new PageReport(document, scrollX, scrollY, media, values[4], nowNanos);
    }
}
