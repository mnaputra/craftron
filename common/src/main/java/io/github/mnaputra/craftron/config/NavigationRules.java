package io.github.mnaputra.craftron.config;

import io.github.mnaputra.craftron.browser.PrivateNetworks;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.browser.media.SignageUri;

import java.net.IDN;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Which addresses a server lets its Videotrons open. The server checks every requested address, and sends the rules
 * to its players so their browsers also stop redirects and links leading to a forbidden address.
 * <p>
 * Domains include their subdomains. The blocklist wins over the allowlist; an empty allowlist allows every domain.
 */
public record NavigationRules(boolean blockPrivateNetworks, List<String> domainAllowlist, List<String> domainBlocklist) {
    /** Used while no server has sent its rules. */
    public static final NavigationRules DEFAULTS = new NavigationRules(true, List.of(), List.of());

    private static final String DEFAULT_HOST = PrivateNetworks.hostOf(UrlSanitizer.DEFAULT_URL);

    public enum Verdict {
        ALLOWED("allowed"),
        INVALID("invalid"),
        PRIVATE_NETWORK("private_network"),
        BLOCKED_DOMAIN("blocked_domain"),
        NOT_ON_ALLOWLIST("not_on_allowlist");

        private final String key;

        Verdict(String key) {
            this.key = key;
        }

        public String translationKey() {
            return "message.craftron.url." + key;
        }
    }

    public NavigationRules {
        domainAllowlist = normalize(domainAllowlist);
        domainBlocklist = normalize(domainBlocklist);
    }

    public Verdict check(String url) {
        if ("about:blank".equals(url) || SignageUri.isSignageUri(url)) {
            return Verdict.ALLOWED;
        }
        String host = PrivateNetworks.hostOf(url);
        if (host == null) {
            return Verdict.INVALID;
        }
        if (blockPrivateNetworks && PrivateNetworks.isPrivateHost(host)) {
            return Verdict.PRIVATE_NETWORK;
        }
        if (matches(host, domainBlocklist)) {
            return Verdict.BLOCKED_DOMAIN;
        }
        // New screens and the Home button show the default page
        if (!domainAllowlist.isEmpty() && !host.equals(DEFAULT_HOST) && !matches(host, domainAllowlist)) {
            return Verdict.NOT_ON_ALLOWLIST;
        }
        return Verdict.ALLOWED;
    }

    /**
     * Rules for frames embedded in an allowed page. Domain lists only apply to pages, or an allowed site could not
     * use its own content providers.
     */
    public Verdict checkEmbedded(String url) {
        return blockPrivateNetworks && PrivateNetworks.isPrivateUrl(url) ? Verdict.PRIVATE_NETWORK : Verdict.ALLOWED;
    }

    private static boolean matches(String host, List<String> domains) {
        for (String domain : domains) {
            if (host.equals(domain)
                    || host.length() > domain.length() && host.endsWith(domain)
                    && host.charAt(host.length() - domain.length() - 1) == '.') {
                return true;
            }
        }
        return false;
    }

    private static List<String> normalize(List<String> domains) {
        return domains.stream().map(NavigationRules::normalizeDomain).filter(Objects::nonNull).distinct().toList();
    }

    /**
     * Accepts what people paste into such lists: {@code *.example.com}, {@code https://example.com/path}, uppercase.
     */
    private static String normalizeDomain(String entry) {
        String domain = entry.trim().toLowerCase(Locale.ROOT);
        int scheme = domain.indexOf("://");
        domain = scheme >= 0 ? domain.substring(scheme + 3) : domain;
        domain = domain.startsWith("*.") ? domain.substring(2) : domain;
        String host = PrivateNetworks.hostOf("http://" + domain);
        try {
            return host == null ? null : IDN.toASCII(host);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
