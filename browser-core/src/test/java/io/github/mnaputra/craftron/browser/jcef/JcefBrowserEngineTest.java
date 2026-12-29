package io.github.mnaputra.craftron.browser.jcef;

import me.friwi.jcefmaven.CefInitializationException;
import org.cef.CefApp.CefAppState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JcefBrowserEngineTest {
    private static final Path PROFILE = Path.of("browser-cache");

    @Test
    void acceptsAnInitializedChromium() {
        assertDoesNotThrow(() -> JcefBrowserEngine.requireInitialized(CefAppState.INITIALIZED, PROFILE));
    }

    @ParameterizedTest
    @EnumSource(value = CefAppState.class, mode = EnumSource.Mode.EXCLUDE, names = "INITIALIZED")
    void rejectsEveryOtherStateWithAMessage(CefAppState state) {
        CefInitializationException failure = assertThrows(CefInitializationException.class,
                () -> JcefBrowserEngine.requireInitialized(state, PROFILE));

        assertFalse(failure.getMessage().isBlank());
    }
}
