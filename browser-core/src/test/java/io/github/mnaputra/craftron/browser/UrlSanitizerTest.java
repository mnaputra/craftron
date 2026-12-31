package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UrlSanitizerTest {

    @Test
    void prependsHttpsWhenSchemeMissing() {
        assertEquals("https://youtube.com/watch?v=dQw4w9WgXcQ",
                UrlSanitizer.sanitize("youtube.com/watch?v=dQw4w9WgXcQ"));
    }

    @Test
    void preservesValidHttpAndHttps() {
        assertEquals("https://example.com/path?a=1", UrlSanitizer.sanitize("https://example.com/path?a=1"));
        assertEquals("http://localhost:8080/dashboard", UrlSanitizer.sanitize("http://localhost:8080/dashboard"));
    }

    @Test
    void allowsAboutBlank() {
        assertEquals("about:blank", UrlSanitizer.sanitize("  ABOUT:BLANK "));
    }

    @Test
    void preservesValidSignageUrisAndRejectsInvalidOnes() {
        assertEquals("craftron://media/gta6", UrlSanitizer.sanitize("  CRAFTRON://MEDIA/GTA6  "));
        assertEquals("craftron://slideshow/a,b?sec=5", UrlSanitizer.sanitize("craftron://slideshow/a,b?sec=5"));
        assertEquals("craftron://cinema/main", UrlSanitizer.sanitize("CRAFTRON://CINEMA"));
        assertEquals("craftron://cinema/hall1?src=%2Fmedia%2Fmelaedit-vp9",
                UrlSanitizer.sanitize("craftron://cinema/hall1?src=/media/melaedit-vp9"));
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize("craftron://media/../bad"));
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize("craftron://cinema/hall1?src=javascript:alert(1)"));
    }

    @Test
    void rejectsUnsafeSchemes() {
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize("file:///C:/Windows/System32"));
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize("javascript:alert(1)"));
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize("chrome://settings"));
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize("data:text/html,<h1>Hi</h1>"));
    }

    @Test
    void handlesBlankAndNull() {
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize(null));
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize("   "));
    }

    @Test
    void keepsAddressesBrowsersAcceptButJavaDoesNot() {
        assertEquals("https://example.com/a%20b?fonts=a%7Cb&x=%7B1%7D&y=[2]&z=100%25#a%23b",
                UrlSanitizer.sanitize("https://example.com/a b?fonts=a|b&x={1}&y=[2]&z=100%#a#b"));
        assertEquals("https://example.com/%5B1%5D?q=%7C", UrlSanitizer.sanitize("https://example.com/[1]?q=%7C"));
        assertEquals("https://my_site.example.com:8080/", UrlSanitizer.sanitize("https://my_site.example.com:8080/"));
    }

    @Test
    void rejectsMalformedHosts() {
        for (String url : new String[]{"https://", "https:///a", "https://a b.com/", "https://%31%32%37.0.0.1/",
                "https://a|b.com/", "https://user@my_site.example/",
                "https://example.com:port/"}) {
            assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize(url), url);
        }
    }

    @Test
    void readsBackslashesLikeBrowsers() {
        assertEquals("https://good.example/@127.0.0.1/", UrlSanitizer.sanitize("https://good.example\\@127.0.0.1/"));
        assertEquals("https://127.0.0.1/@good.example", UrlSanitizer.sanitize("https://127.0.0.1\\@good.example"));
    }

    @Test
    void neverExceedsTheLengthLimit() {
        String url = "https://example.com/?q=" + "\u00e9".repeat(UrlSanitizer.MAX_URL_LENGTH - 30);
        assertTrue(url.length() <= UrlSanitizer.MAX_URL_LENGTH);
        assertEquals(UrlSanitizer.DEFAULT_URL, UrlSanitizer.sanitize(url));
        assertTrue(UrlSanitizer.sanitize("https://example.com/" + "a".repeat(10_000)).length()
                <= UrlSanitizer.MAX_URL_LENGTH);
    }
}
