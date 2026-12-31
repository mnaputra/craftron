package io.github.mnaputra.craftron.browser;

import io.github.mnaputra.craftron.browser.media.SignageUri;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates and normalizes user-entered URLs before passing them to Chromium.
 * Blocks local filesystem and script-injection schemes by default.
 */
public final class UrlSanitizer {
    public static final String DEFAULT_URL = "https://example.com";
    public static final int MAX_URL_LENGTH = 2048;

    private static final Pattern SCHEME_AND_AUTHORITY = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*://[^/\\\\?#]*");
    private static final Pattern ESCAPE = Pattern.compile("%[0-9A-Fa-f]{2}");
    /** Hosts that {@link URI} does not recognize, such as {@code my_site.example}. */
    private static final Pattern UNUSUAL_HOST = Pattern.compile("[A-Za-z0-9._-]+(:[0-9]{1,5})?");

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
        if (lower.startsWith("craftron://")) {
            return SignageUri.parse(trimmed).map(SignageUri::canonicalUri).orElse(DEFAULT_URL);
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
            URI uri = new URI(escapeIllegalCharacters(trimmed));
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                return DEFAULT_URL;
            }
            boolean hostKnown = uri.getHost() != null && !uri.getHost().isBlank();
            if (!hostKnown && (uri.getRawAuthority() == null || !UNUSUAL_HOST.matcher(uri.getRawAuthority()).matches())) {
                return DEFAULT_URL;
            }
            // Escaping non-ASCII characters can make the URL longer than network packets allow
            String ascii = uri.toASCIIString();
            return ascii.length() > MAX_URL_LENGTH ? DEFAULT_URL : ascii;
        } catch (URISyntaxException ignored) {
            return DEFAULT_URL;
        }
    }

    /**
     * Escapes characters that browsers accept behind the host although {@link URI} does not, e.g. in
     * {@code https://example.com/?fonts=a|b}. The host itself is left alone, so that anything unusual in it is still
     * noticed.
     */
    public static String escapeIllegalCharacters(String url) {
        Matcher authority = SCHEME_AND_AUTHORITY.matcher(url);
        if (!authority.lookingAt()) {
            return url;
        }
        StringBuilder escaped = new StringBuilder(authority.group());
        boolean inPath = true;
        boolean inFragment = false;
        for (int i = authority.end(); i < url.length(); i++) {
            char c = url.charAt(i);
            boolean illegal = c <= ' ' || c == 0x7f || "\"<>\\^`{|}".indexOf(c) >= 0
                    || inPath && (c == '[' || c == ']')
                    || inFragment && c == '#'
                    || c == '%' && !ESCAPE.matcher(url).region(i, url.length()).lookingAt();
            if (inPath && c == '\\') {
                escaped.append('/'); // As browsers do
            } else if (illegal) {
                escaped.append('%').append(HexFormat.of().withUpperCase().toHexDigits((byte) c));
            } else {
                escaped.append(c);
            }
            inPath &= c != '?' && c != '#';
            inFragment |= c == '#';
        }
        return escaped.toString();
    }
}
