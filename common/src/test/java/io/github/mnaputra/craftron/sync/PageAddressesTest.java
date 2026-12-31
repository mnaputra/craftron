package io.github.mnaputra.craftron.sync;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageAddressesTest {
    @ParameterizedTest
    @CsvSource({
            "https://example.com, https://example.com/",
            "https://www.example.com/a/, http://example.com/a",
            "https://example.com/a?utm_source=x&b=1, https://example.com/a?b=1",
            "https://www.youtube.com/watch?v=abc&t=10s&list=RD1, https://youtu.be/abc?si=xyz",
            "https://example.com/?fonts=a|b, https://example.com/?fonts=a%7Cb",
            "https://m.youtube.com/watch?app=desktop&v=abc, https://www.youtube.com/watch?v=abc",
    })
    void samePage(String a, String b) {
        assertTrue(PageAddresses.samePage(a, b));
    }

    @ParameterizedTest
    @CsvSource({
            "https://example.com/a, https://example.com/b",
            "https://example.com/?p=1, https://example.com/?p=2",
            "https://example.com/#/one, https://example.com/#/two",
            "https://example.com:8080/, https://example.com/",
            "https://www.youtube.com/watch?v=abc, https://www.youtube.com/watch?v=abd",
            "https://www.youtube.com/, https://www.youtube.com/watch?v=abc",
    })
    void differentPages(String a, String b) {
        assertFalse(PageAddresses.samePage(a, b));
    }

    @Test
    void unknownAddressIsNoPage() {
        assertFalse(PageAddresses.samePage(null, "https://example.com"));
        assertFalse(PageAddresses.samePage("", "https://example.com"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://www.youtube.com/watch?v=abc",
            "https://example.com/blog/how-to-login-faster",
            "https://example.com/search?q=token",
            "https://example.com/codes?code=5",
            "https://example.com/?fonts=a|b",
            "https://my_site.example.com/",
            "craftron://media/gta6",
            "craftron://slideshow/gta6,promo?sec=5",
            "craftron://cinema/main",
            "craftron://cinema/hall1?src=/media/melaedit-vp9",
    })
    void ordinaryPagesAreShared(String address) {
        assertTrue(PageAddresses.isShareable(address));
    }

    @Test
    void signageCanonicalEquality() {
        assertTrue(PageAddresses.samePage("CRAFTRON://MEDIA/GTA6", "craftron://media/gta6"));
        assertTrue(PageAddresses.samePage("craftron://slideshow/a,b", "craftron://slideshow/a,b?sec=8"));
        assertTrue(PageAddresses.samePage("CRAFTRON://CINEMA", "craftron://cinema/main"));
        assertFalse(PageAddresses.samePage("craftron://media/a", "craftron://media/b"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://accounts.google.com/v3/signin/identifier",
            "https://github.com/login",
            "https://example.com/callback?code=abc&state=def",
            "https://example.com/cb#access_token=abc&token_type=bearer",
            "https://example.com/reset?token=abc",
            "https://user:pass@example.com/",
            "about:blank",
            "file:///etc/passwd",
            "chrome-error://chromewebdata/",
            "",
    })
    void loginAndLocalPagesStayPersonal(String address) {
        assertFalse(PageAddresses.isShareable(address));
    }
}
