package io.github.mnaputra.craftron.browser.media;

/**
 * RFC 9110 single byte-range parser for HTTP {@code Range} requests.
 */
public record ByteRange(long start, long end) {
    public sealed interface ParseResult permits Valid, Unsatisfiable, Ignored {}

    public record Valid(ByteRange range) implements ParseResult {}

    public record Unsatisfiable(long totalSize) implements ParseResult {}

    public record Ignored() implements ParseResult {}

    private static final Ignored IGNORED = new Ignored();

    public long length() {
        return end - start + 1L;
    }

    public String contentRangeHeader(long totalSize) {
        return "bytes " + start + "-" + end + "/" + totalSize;
    }

    public static ParseResult parse(String header, long totalSize) {
        if (header == null || header.isBlank() || totalSize < 0) {
            return IGNORED;
        }
        String trimmed = header.trim();
        if (!trimmed.regionMatches(true, 0, "bytes=", 0, 6)) {
            return IGNORED;
        }
        String spec = trimmed.substring(6).trim();
        // Multi-range requests fall back to full 200 OK per RFC 9110.
        if (spec.isEmpty() || spec.indexOf(',') >= 0) {
            return IGNORED;
        }
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return IGNORED;
        }
        String startPart = spec.substring(0, dash).trim();
        String endPart = spec.substring(dash + 1).trim();
        if (totalSize == 0) {
            return new Unsatisfiable(0);
        }
        try {
            if (startPart.isEmpty()) {
                // Suffix range: bytes=-N
                if (endPart.isEmpty()) {
                    return IGNORED;
                }
                long suffix = Long.parseLong(endPart);
                if (suffix <= 0) {
                    return new Unsatisfiable(totalSize);
                }
                long start = Math.max(0L, totalSize - suffix);
                return new Valid(new ByteRange(start, totalSize - 1L));
            }
            long start = Long.parseLong(startPart);
            if (start < 0 || start >= totalSize) {
                return new Unsatisfiable(totalSize);
            }
            if (endPart.isEmpty()) {
                // Open-ended range: bytes=N-
                return new Valid(new ByteRange(start, totalSize - 1L));
            }
            long end = Long.parseLong(endPart);
            if (end < start) {
                return new Unsatisfiable(totalSize);
            }
            return new Valid(new ByteRange(start, Math.min(end, totalSize - 1L)));
        } catch (NumberFormatException e) {
            return IGNORED;
        }
    }
}
