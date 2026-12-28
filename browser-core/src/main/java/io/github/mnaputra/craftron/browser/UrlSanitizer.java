package io.github.mnaputra.craftron.browser;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Validates and normalizes user-entered URLs before passing them to Chromium.
 * Blocks local filesystem and script-injection schemes by default.
 */
public final class UrlSanitizer {
    public static final String DEFAULT_URL = "https://example.com";
    public static final int MAX_URL_LENGTH = 2048;

    private UrlSanitizer() {}

    /**
     * Normalizes a raw user input into a safe http(s) or about:blank URL.
     *
     * @param rawInput raw text from GUI or server sync packet
     * @return sanitized URL, or {@link #DEFAULT_URL} if blank/invalid
     */
    public static String sanitize(String rawInput) {
        if (rawInput == null) {
            return DEFAULT_URL;
        }
        String trimmed = rawInput.trim();
        if (trimmed.isEmpty()) {
            return DEFAULT_URL;
        }
        if (trimmed.length() > MAX_URL_LENGTH) {
            trimmed = trimmed.substring(0, MAX_URL_LENGTH);
        }

        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.equals("about:blank")) {
            return "about:blank";
        }

        // Reject unsafe schemes explicitly
        if (lower.startsWith("file:")
                || lower.startsWith("javascript:")
                || lower.startsWith("data:")
                || lower.startsWith("chrome:")
                || lower.startsWith("devtools:")
                || lower.startsWith("vbscript:")) {
            return DEFAULT_URL;
        }

        // Prepend https:// when scheme is omitted (e.g. "youtube.com")
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            if (trimmed.contains("://")) {
                return DEFAULT_URL;
            }
            trimmed = "https://" + trimmed;
        }

        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                return DEFAULT_URL;
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                return DEFAULT_URL;
            }
            return uri.toASCIIString();
        } catch (URISyntaxException ignored) {
            return DEFAULT_URL;
        }
    }
}
