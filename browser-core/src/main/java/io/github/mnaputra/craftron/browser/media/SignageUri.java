package io.github.mnaputra.craftron.browser.media;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Parsed representation of Craftron's internal signage and cinema URI schemes:
 * <ul>
 *     <li>Single media: {@code craftron://media/<id>}</li>
 *     <li>Slideshow: {@code craftron://slideshow/<id1>,<id2>,...?sec=<N>}</li>
 *     <li>Cinema room: {@code craftron://cinema/<roomId>[?src=<urlOrMediaPath>]}</li>
 * </ul>
 */
public record SignageUri(Kind kind, List<String> mediaIds, int intervalSeconds, String sourceUrl) {
    public static final String SCHEME = "craftron";
    public static final String PREFIX = SCHEME + "://";
    public static final String HOST_MEDIA = "media";
    public static final String HOST_SLIDESHOW = "slideshow";
    public static final String HOST_CINEMA = "cinema";
    public static final String DEFAULT_CINEMA_ROOM = "main";
    public static final int DEFAULT_INTERVAL_SECONDS = 8;
    public static final int MIN_INTERVAL_SECONDS = 1;
    public static final int MAX_INTERVAL_SECONDS = 3600;
    public static final int MAX_SLIDES = 32;

    public enum Kind {
        MEDIA,
        SLIDESHOW,
        CINEMA
    }

    public SignageUri(Kind kind, List<String> mediaIds, int intervalSeconds) {
        this(kind, mediaIds, intervalSeconds, "");
    }

    public SignageUri {
        Objects.requireNonNull(kind, "kind");
        mediaIds = List.copyOf(mediaIds);
        if (mediaIds.isEmpty()) {
            throw new IllegalArgumentException("mediaIds must not be empty");
        }
        if ((kind == Kind.MEDIA || kind == Kind.CINEMA) && mediaIds.size() != 1) {
            throw new IllegalArgumentException(kind + " signage URI must have exactly one ID");
        }
        if (mediaIds.size() > MAX_SLIDES) {
            throw new IllegalArgumentException("Slideshow exceeds max slides: " + MAX_SLIDES);
        }
        for (String id : mediaIds) {
            if (!ServerMediaStore.isValidId(id)) {
                throw new IllegalArgumentException("Invalid media/room ID: " + id);
            }
        }
        intervalSeconds = Math.clamp(intervalSeconds, MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS);
        sourceUrl = sourceUrl == null ? "" : sourceUrl.trim();
        if (kind == Kind.CINEMA && !sourceUrl.isEmpty() && !isAllowedCinemaSource(sourceUrl)) {
            throw new IllegalArgumentException("Invalid cinema source URL: " + sourceUrl);
        }
    }

    public String primaryId() {
        return mediaIds.getFirst();
    }

    public String canonicalUri() {
        return switch (kind) {
            case MEDIA -> PREFIX + HOST_MEDIA + "/" + mediaIds.getFirst();
            case SLIDESHOW -> PREFIX + HOST_SLIDESHOW + "/" + String.join(",", mediaIds) + "?sec=" + intervalSeconds;
            case CINEMA -> {
                String base = PREFIX + HOST_CINEMA + "/" + mediaIds.getFirst();
                yield sourceUrl.isEmpty()
                        ? base
                        : base + "?src=" + URLEncoder.encode(sourceUrl, StandardCharsets.UTF_8);
            }
        };
    }

    public static boolean isSignageUri(String raw) {
        return parse(raw).isPresent();
    }

    public static boolean isAllowedCinemaSource(String src) {
        if (src == null) {
            return false;
        }
        String trimmed = src.trim();
        if (trimmed.isEmpty()) {
            return true;
        }
        if (trimmed.startsWith("/media/")) {
            return ServerMediaStore.isValidId(trimmed.substring("/media/".length()));
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme();
            return (scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")))
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException ignored) {
            return false;
        }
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
        String host;
        String path;
        if (slashIdx < 0) {
            host = rest.toLowerCase(Locale.ROOT);
            path = "";
        } else if (slashIdx == 0) {
            return Optional.empty();
        } else {
            host = rest.substring(0, slashIdx).toLowerCase(Locale.ROOT);
            path = rest.substring(slashIdx + 1);
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }

        if (HOST_CINEMA.equals(host)) {
            if (path.contains("/") || path.contains("\\") || path.contains("..")) {
                return Optional.empty();
            }
            String roomId = path.isEmpty() ? DEFAULT_CINEMA_ROOM : path.trim().toLowerCase(Locale.ROOT);
            if (!ServerMediaStore.isValidId(roomId)) {
                return Optional.empty();
            }
            String src = parseQueryParam(query, "src");
            if (src != null) {
                if (!isAllowedCinemaSource(src)) {
                    return Optional.empty();
                }
            } else {
                src = "";
            }
            return Optional.of(new SignageUri(Kind.CINEMA, List.of(roomId), DEFAULT_INTERVAL_SECONDS, src));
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
        String value = parseQueryParam(query, "sec");
        if (value == null || value.isEmpty()) {
            return DEFAULT_INTERVAL_SECONDS;
        }
        try {
            return Math.clamp(Integer.parseInt(value), MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS);
        } catch (NumberFormatException ignored) {
            return DEFAULT_INTERVAL_SECONDS;
        }
    }

    private static String parseQueryParam(String query, String targetKey) {
        if (query == null || query.isEmpty()) {
            return null;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = pair.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            if (targetKey.equals(key)) {
                String rawVal = pair.substring(eq + 1);
                try {
                    return URLDecoder.decode(rawVal, StandardCharsets.UTF_8).trim();
                } catch (IllegalArgumentException ignored) {
                    return rawVal.trim();
                }
            }
        }
        return null;
    }
}
