package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
