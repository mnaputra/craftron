package io.github.mnaputra.craftron.sync;

import io.github.mnaputra.craftron.browser.PrivateNetworks;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.browser.media.SignageUri;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Decides which page addresses mean the same page, and which ones must stay on the player's own screen.
 */
public final class PageAddresses {
    private static final Set<String> LOGIN_SUBDOMAINS = Set.of(
            "accounts", "login", "signin", "auth", "oauth", "sso", "passport", "appleid");
    private static final Set<String> LOGIN_PATHS = Set.of(
            "login", "log-in", "signin", "sign-in", "sign_in", "servicelogin", "wp-login.php", "oauth", "oauth2",
            "authorize", "sso", "saml", "saml2", "reset-password", "password-reset", "password_reset", "forgot-password");
    private static final Set<String> SECRET_PARAMETERS = Set.of(
            "access_token", "id_token", "refresh_token", "auth_token", "token", "reset_token", "session_id", "sessionid",
            "samlresponse", "password", "passwd", "otp");
    private static final Set<String> TRACKING_PARAMETERS = Set.of("fbclid", "gclid", "igshid", "si", "pp");

    private PageAddresses() {}

    /**
     * Whether two addresses show the same page. Sites rewrite their own address (adding {@code www}, dropping
     * tracking parameters); treating that as navigation would reload the page for everyone.
     */
    public static boolean samePage(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.equals(b)) {
            return true;
        }
        var sigA = SignageUri.parse(a);
        var sigB = SignageUri.parse(b);
        if (sigA.isPresent() && sigB.isPresent()) {
            return sigA.get().canonicalUri().equals(sigB.get().canonicalUri());
        }
        return key(a).equals(key(b));
    }

    private static String key(String address) {
        URI uri = parse(address);
        String host = PrivateNetworks.hostOf(address);
        if (uri == null || host == null) {
            return address;
        }
        host = host.startsWith("www.") ? host.substring(4) : host;
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }

        String videoId = youTubeVideoId(host, path, uri.getRawQuery());
        if (videoId != null) {
            return "youtube:" + videoId;
        }
        String query = uri.getRawQuery() == null ? "" : Arrays.stream(uri.getRawQuery().split("&"))
                .filter(parameter -> !isTracking(name(parameter)))
                .collect(Collectors.joining("&"));
        String fragment = uri.getRawFragment() == null ? "" : uri.getRawFragment();
        return host + (uri.getPort() < 0 ? "" : ":" + uri.getPort()) + path + "?" + query + "#" + fragment;
    }

    private static URI parse(String address) {
        try {
            return new URI(UrlSanitizer.escapeIllegalCharacters(address));
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static String youTubeVideoId(String host, String path, String query) {
        if (host.equals("youtu.be") && path.length() > 1) {
            return path.substring(1);
        }
        boolean youTube = host.equals("youtube.com") || host.equals("m.youtube.com") || host.equals("music.youtube.com");
        if (!youTube || !path.equals("/watch") || query == null) {
            return null;
        }
        for (String parameter : query.split("&")) {
            if (parameter.startsWith("v=") && parameter.length() > 2) {
                return parameter.substring(2);
            }
        }
        return null;
    }

    private static boolean isTracking(String name) {
        return name.isEmpty() || name.startsWith("utm_") || TRACKING_PARAMETERS.contains(name);
    }

    private static String name(String parameter) {
        int equals = parameter.indexOf('=');
        return (equals < 0 ? parameter : parameter.substring(0, equals)).toLowerCase(Locale.ROOT);
    }

    /**
     * Whether a page a player went to may be shown to everyone. Login pages are personal, and their addresses can
     * carry credentials that would log other players into this player's account.
     */
    public static boolean isShareable(String address) {
        if (address == null || address.length() > UrlSanitizer.MAX_URL_LENGTH) {
            return false;
        }
        if (SignageUri.isSignageUri(address)) {
            return true;
        }
        URI uri = parse(address);
        String host = PrivateNetworks.hostOf(address);
        if (uri == null || host == null || uri.getRawAuthority() == null || uri.getRawAuthority().indexOf('@') >= 0) {
            return false;
        }
        boolean web = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
        if (!web) {
            return false;
        }
        int firstDot = host.indexOf('.');
        if (firstDot > 0 && LOGIN_SUBDOMAINS.contains(host.substring(0, firstDot))) {
            return false;
        }
        if (uri.getRawPath() != null) {
            for (String segment : uri.getRawPath().toLowerCase(Locale.ROOT).split("/")) {
                if (LOGIN_PATHS.contains(segment)) {
                    return false;
                }
            }
        }
        return !carriesSecret(uri.getRawQuery()) && !carriesSecret(uri.getRawFragment());
    }

    private static boolean carriesSecret(String parameters) {
        if (parameters == null) {
            return false;
        }
        boolean code = false;
        boolean state = false;
        for (String parameter : parameters.split("[&?]")) {
            String name = name(parameter);
            if (SECRET_PARAMETERS.contains(name)) {
                return true;
            }
            code |= name.equals("code");
            state |= name.equals("state");
        }
        return code && state; // OAuth redirect
    }
}
