package io.github.mnaputra.craftron.browser.jcef;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SpatialAudioScriptTest {

    @Test
    void formatsArgumentsWithDotDecimalsRegardlessOfSystemLocale() {
        Locale previous = Locale.getDefault();
        try {
            // Indonesian locale uses ',' as decimal separator, which would corrupt the JS argument list
            Locale.setDefault(Locale.forLanguageTag("id-ID"));
            String js = SpatialAudioScript.build(0.5f, -0.25f);
            assertTrue(js.stripTrailing().endsWith("(0.500,-0.250);"), js);
        } finally {
            Locale.setDefault(previous);
        }
    }
}
