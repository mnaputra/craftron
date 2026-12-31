package io.github.mnaputra.craftron.browser.media;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Parsed representation of Craftron's internal zero-Chromium signage URI schemes:
 * <ul>
 *     <li>Single media: {@code craftron://media/<id>}</li>
 *     <li>Slideshow: {@code craftron://slideshow/<id1>,<id2>,...?sec=<N>}</li>
 * </ul>
 */
public record SignageUri(Kind kind, List<String> mediaIds, int intervalSeconds) {
    public static final String SCHEME = "craftron";
    public static final String PREFIX = SCHEME + "://";
    public static final String HOST_MEDIA = "media";
    public static final String HOST_SLIDESHOW = "slideshow";
    public static final int DEFAULT_INTERVAL_SECONDS = 8;
    public static final int MIN_INTERVAL_SECONDS = 1;
    public static final int MAX_INTERVAL_SECONDS = 3600;
    public static final int MAX_SLIDES = 32;

    public enum Kind {
        MEDIA,
        SLIDESHOW
    }

    public SignageUri {
        Objects.requireNonNull(kind, "kind");
        mediaIds = List.copyOf(mediaIds);
        if (mediaIds.isEmpty()) {
            throw new IllegalArgumentException("mediaIds must not be empty");
        }
        if (kind == Kind.MEDIA && mediaIds.size() != 1) {
            throw new IllegalArgumentException("MEDIA signage URI must have exactly one media ID");
        }
        if (mediaIds.size() > MAX_SLIDES) {
            throw new IllegalArgumentException("Slideshow exceeds max slides: " + MAX_SLIDES);
        }
        for (String id : mediaIds) {
            if (!ServerMediaStore.isValidId(id)) {
                throw new IllegalArgumentException("Invalid media ID: " + id);
            }
        }
        intervalSeconds = Math.clamp(intervalSeconds, MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS);
    }

    public String primaryId() {
        return mediaIds.getFirst();
    }

    public String canonicalUri() {
        if (kind == Kind.MEDIA) {
            return PREFIX + HOST_MEDIA + "/" + mediaIds.getFirst();
        }
        return PREFIX + HOST_SLIDESHOW + "/" + String.join(",", mediaIds) + "?sec=" + intervalSeconds;
    }

    public static boolean isSignageUri(String raw) {
        return parse(raw).isPresent();
    }

    public static Optional<SignageUri> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        if (trimmed.length() <= PREFIX.length()
                || !trimmed.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            return Optional.empty();
        }
        String rest = trimmed.substring(PREFIX.length());
        int hashIdx = rest.indexOf('#');
        if (hashIdx >= 0) {
            rest = rest.substring(0, hashIdx);
        }
        String query = "";
        int queryIdx = rest.indexOf('?');
        if (queryIdx >= 0) {
            query = rest.substring(queryIdx + 1);
            rest = rest.substring(0, queryIdx);
        }
        int slashIdx = rest.indexOf('/');
        if (slashIdx <= 0) {
            return Optional.empty();
        }
        String host = rest.substring(0, slashIdx).toLowerCase(Locale.ROOT);
        String path = rest.substring(slashIdx + 1);
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.isEmpty() || path.contains("/") || path.contains("\\") || path.contains("..")) {
            return Optional.empty();
        }

        if (HOST_MEDIA.equals(host)) {
            String id = path.trim().toLowerCase(Locale.ROOT);
            if (!ServerMediaStore.isValidId(id)) {
                return Optional.empty();
            }
            return Optional.of(new SignageUri(Kind.MEDIA, List.of(id), DEFAULT_INTERVAL_SECONDS));
        }

        if (HOST_SLIDESHOW.equals(host)) {
            String[] parts = path.split(",", -1);
            if (parts.length == 0 || parts.length > MAX_SLIDES) {
                return Optional.empty();
            }
            List<String> ids = new ArrayList<>(parts.length);
            for (String part : parts) {
                String id = part.trim().toLowerCase(Locale.ROOT);
                if (!ServerMediaStore.isValidId(id)) {
                    return Optional.empty();
                }
                ids.add(id);
            }
            int interval = parseIntervalSeconds(query);
            return Optional.of(new SignageUri(Kind.SLIDESHOW, ids, interval));
        }

        return Optional.empty();
    }

    private static int parseIntervalSeconds(String query) {
        if (query == null || query.isEmpty()) {
            return DEFAULT_INTERVAL_SECONDS;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = pair.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String value = pair.substring(eq + 1).trim();
            if ("sec".equals(key)) {
                try {
                    return Math.clamp(Integer.parseInt(value), MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS);
                } catch (NumberFormatException ignored) {
                    return DEFAULT_INTERVAL_SECONDS;
                }
            }
        }
        return DEFAULT_INTERVAL_SECONDS;
    }
}
