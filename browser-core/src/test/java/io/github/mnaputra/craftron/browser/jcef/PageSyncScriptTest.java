package io.github.mnaputra.craftron.browser.jcef;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageSyncScriptTest {
    @Test
    void numbersAreJavaScriptInEveryLanguage() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("id-ID"));
            assertEquals("window.__craftronSync&&window.__craftronSync.apply(true,1234.500,1.250);",
                    PageSyncScript.applyMedia(true, 1234.5, 1.25));
            assertEquals("window.__craftronSync&&window.__craftronSync.scroll(0,12345);",
                    PageSyncScript.scrollTo(0, 12345));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void usesTheFunctionThatIsRegistered() {
        assertTrue(PageSyncScript.INSTALL.contains(PageSyncScript.QUERY_FUNCTION + "({request:"));
    }

    @Test
    void recognizesYouTubeAds() {
        assertTrue(PageSyncScript.INSTALL.contains(".ad-showing,.ad-interrupting"));
    }
}
