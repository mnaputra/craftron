package io.github.mnaputra.craftron.config;

import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.config.NavigationRules.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NavigationRulesTest {
    private static NavigationRules allowing(String... domains) {
        return new NavigationRules(true, List.of(domains), List.of());
    }

    private static NavigationRules blocking(String... domains) {
        return new NavigationRules(true, List.of(), List.of(domains));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:25565/", "http://127.0.0.1/", "http://192.168.1.1/admin", "http://10.0.0.5/",
            "http://172.16.0.1/", "http://[::1]/", "http://2130706433/", "http://169.254.169.254/latest/meta-data",
            "http://router.local/", "http://0x7f.1/"})
    void privateNetworksAreBlockedByDefault(String url) {
        assertEquals(Verdict.PRIVATE_NETWORK, NavigationRules.DEFAULTS.check(url));
        assertEquals(Verdict.PRIVATE_NETWORK, NavigationRules.DEFAULTS.checkEmbedded(url));
        NavigationRules open = new NavigationRules(false, List.of(), List.of());
        assertEquals(Verdict.ALLOWED, open.check(url));
        assertEquals(Verdict.ALLOWED, open.checkEmbedded(url));
    }

    @Test
    void allowlistDoesNotOpenPrivateNetworks() {
        assertEquals(Verdict.PRIVATE_NETWORK, allowing("192.168.1.1", "localhost").check("http://192.168.1.1/"));
    }

    @Test
    void publicPagesAreAllowedByDefault() {
        assertEquals(Verdict.ALLOWED, NavigationRules.DEFAULTS.check("https://www.youtube.com/watch?v=abc"));
        assertEquals(Verdict.ALLOWED, NavigationRules.DEFAULTS.check("http://8.8.8.8/"));
    }

    @Test
    void domainsIncludeSubdomainsButNotLookalikes() {
        NavigationRules rules = blocking("bad.example");
        assertEquals(Verdict.BLOCKED_DOMAIN, rules.check("https://bad.example/"));
        assertEquals(Verdict.BLOCKED_DOMAIN, rules.check("https://WWW.Bad.Example./x"));
        assertEquals(Verdict.ALLOWED, rules.check("https://notbad.example/"));
        assertEquals(Verdict.ALLOWED, rules.check("https://bad.example.org/"));
        assertEquals(Verdict.ALLOWED, rules.check("https://good.example/?u=bad.example"));
    }

    @Test
    void userInfoDoesNotHideTheHost() {
        assertEquals(Verdict.NOT_ON_ALLOWLIST, allowing("youtube.com").check("https://youtube.com@evil.example/"));
        assertEquals(Verdict.PRIVATE_NETWORK, NavigationRules.DEFAULTS.check("https://youtube.com@127.0.0.1/"));
    }

    @Test
    void allowlistRestrictsPagesButNotEmbeddedContent() {
        NavigationRules rules = allowing("youtube.com");
        assertEquals(Verdict.ALLOWED, rules.check("https://m.youtube.com/"));
        assertEquals(Verdict.NOT_ON_ALLOWLIST, rules.check("https://vimeo.com/"));
        assertEquals(Verdict.ALLOWED, rules.checkEmbedded("https://ads.example.net/"));
    }

    @Test
    void blocklistWinsOverAllowlist() {
        NavigationRules rules = new NavigationRules(true, List.of("example.org"), List.of("bad.example.org"));
        assertEquals(Verdict.ALLOWED, rules.check("https://good.example.org/"));
        assertEquals(Verdict.BLOCKED_DOMAIN, rules.check("https://bad.example.org/"));
    }

    @Test
    void defaultPageStaysAvailable() {
        assertEquals(Verdict.ALLOWED, allowing("youtube.com").check(UrlSanitizer.DEFAULT_URL));
        assertEquals(Verdict.ALLOWED, allowing("youtube.com").check("about:blank"));
    }

    @Test
    void signageUrisAreAllowedEvenWithStrictRules() {
        NavigationRules strict = new NavigationRules(true, List.of("youtube.com"), List.of());
        assertEquals(Verdict.ALLOWED, strict.check("craftron://media/gta6"));
        assertEquals(Verdict.ALLOWED, strict.check("craftron://slideshow/a,b?sec=5"));
        assertEquals(Verdict.ALLOWED, strict.check("craftron://cinema/main"));
        assertEquals(Verdict.ALLOWED, strict.check("craftron://cinema/hall1?src=/media/melaedit-vp9"));
    }

    @Test
    void entriesAreNormalized() {
        assertEquals(List.of("example.org", "b.example", "xn--mnchen-3ya.example"),
                allowing("*.Example.org", "https://b.example:8080/path", " example.org. ", "", "münchen.example")
                        .domainAllowlist());
    }

    @Test
    void addressesWithoutHostAreInvalid() {
        assertEquals(Verdict.INVALID, NavigationRules.DEFAULTS.check("nonsense"));
    }
}
